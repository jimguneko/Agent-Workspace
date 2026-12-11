"""Room PIN & Join Authentication Router (spec 1.txt §4, 3.txt §3).

- Room PINs are 4 digits, hashed with Argon2id (`argon2-cffi`).
- Lockout after 5 failed attempts within 15 minutes (`HTTP 429`).
- Successful join issues an `rs_<slug>_<32chars>` Bearer token stored only as
  an Argon2id hash in `room_sessions`.
"""
from __future__ import annotations

import re
import secrets
import string
import uuid
from datetime import datetime, timedelta, timezone

from argon2 import PasswordHasher
from fastapi import APIRouter, Depends, HTTPException, Request, status
from pydantic import BaseModel, Field
from sqlalchemy import delete, func, select

from app.core.agent_tokens import slugify
from app.core.security import require_role
from app.models.auth import RoomJoinAttempt, RoomPin, RoomSession
from app.models.core import Room, User

router = APIRouter(prefix="/api/v1/auth", tags=["auth"])

MAX_FAILED_ATTEMPTS = 5
LOCKOUT_WINDOW_MINUTES = 15

_PIN_RE = re.compile(r"^\d{4}$")
_SESSION_TOKEN_RE = re.compile(r"^rs_[a-z0-9\-_]{1,64}_[a-z0-9]{32}$")
_ALPHABET = string.ascii_lowercase + string.digits
_ph = PasswordHasher()

_session_factory = None


def set_session_factory(factory) -> None:
    global _session_factory
    _session_factory = factory


def hash_pin(pin: str) -> str:
    if not _PIN_RE.match(pin or ""):
        raise ValueError("PIN must be 4 digits")
    return _ph.hash(pin)


def verify_pin(pin: str, pin_hash: str) -> bool:
    if not _PIN_RE.match(pin or ""):
        return False
    try:
        return _ph.verify(pin_hash, pin)
    except Exception:
        return False


def generate_room_session_token(display_name: str) -> str:
    rand = "".join(secrets.choice(_ALPHABET) for _ in range(32))
    return f"rs_{slugify(display_name)}_{rand}"


def hash_room_session_token(token: str) -> str:
    return _ph.hash(token)


def verify_room_session_token(token: str, token_hash: str) -> bool:
    if not _SESSION_TOKEN_RE.match(token or ""):
        return False
    try:
        return _ph.verify(token_hash, token)
    except Exception:
        return False


class SetRoomPinBody(BaseModel):
    pin: str = Field(..., min_length=4, max_length=4)


class JoinRoomBody(BaseModel):
    room_id: str
    pin: str
    display_name: str = "Member"


def _require_db():
    if _session_factory is None:
        raise HTTPException(status_code=500, detail="Database session factory not configured")
    return _session_factory


def _parse_uuid(raw: str) -> uuid.UUID:
    try:
        return uuid.UUID(str(raw))
    except Exception as exc:
        raise HTTPException(status_code=400, detail="Invalid room_id UUID") from exc


@router.put("/rooms/{room_id}/pin")
async def set_room_pin(
    room_id: str,
    body: SetRoomPinBody,
    _user: dict = Depends(require_role("ADMIN", "MODERATOR")),
) -> dict:
    if not _PIN_RE.match(body.pin or ""):
        raise HTTPException(status_code=400, detail="PIN must be exactly 4 digits")
    rid = _parse_uuid(room_id)
    factory = _require_db()
    async with factory() as session:
        room = (await session.execute(select(Room).where(Room.id == rid))).scalar_one_or_none()
        if room is None:
            raise HTTPException(status_code=404, detail="Room not found")
        pin_hash = hash_pin(body.pin)
        existing = (await session.execute(select(RoomPin).where(RoomPin.room_id == rid))).scalar_one_or_none()
        if existing is None:
            session.add(RoomPin(room_id=rid, pin_hash=pin_hash))
        else:
            existing.pin_hash = pin_hash
            existing.updated_at = datetime.now(timezone.utc)
        await session.commit()
    return {"room_id": str(rid), "pin_configured": True}


@router.post("/room/join")
async def join_room_with_pin(body: JoinRoomBody, request: Request) -> dict:
    """Public Room Join endpoint with Argon2 PIN check + 5-failures/15-min lockout."""
    rid = _parse_uuid(body.room_id)
    room_key = str(rid)
    client_host = (request.client.host if request.client else None) or "unknown"
    client_key = f"{client_host}"
    now = datetime.now(timezone.utc)
    cutoff = now - timedelta(minutes=LOCKOUT_WINDOW_MINUTES)

    factory = _require_db()
    async with factory() as session:
        failed_count = (
            await session.execute(
                select(func.count())
                .select_from(RoomJoinAttempt)
                .where(
                    RoomJoinAttempt.room_key == room_key,
                    RoomJoinAttempt.client_key == client_key,
                    RoomJoinAttempt.succeeded.is_(False),
                    RoomJoinAttempt.attempted_at >= cutoff,
                )
            )
        ).scalar_one()
        if failed_count >= MAX_FAILED_ATTEMPTS:
            raise HTTPException(
                status_code=status.HTTP_429_TOO_MANY_REQUESTS,
                detail="Locked out after 5 failed PIN attempts within 15 minutes",
            )

        if not _PIN_RE.match(body.pin or ""):
            session.add(
                RoomJoinAttempt(
                    room_key=room_key,
                    client_key=client_key,
                    succeeded=False,
                    attempted_at=now,
                )
            )
            await session.commit()
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid PIN")

        pin_row = (await session.execute(select(RoomPin).where(RoomPin.room_id == rid))).scalar_one_or_none()
        if pin_row is None:
            raise HTTPException(status_code=404, detail="Room PIN not configured")

        if not verify_pin(body.pin, pin_row.pin_hash):
            session.add(
                RoomJoinAttempt(
                    room_key=room_key,
                    client_key=client_key,
                    succeeded=False,
                    attempted_at=now,
                )
            )
            await session.commit()
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid PIN")

        # Valid PIN: clear prior failures in window, create member user + Argon2 session token
        await session.execute(
            delete(RoomJoinAttempt).where(
                RoomJoinAttempt.room_key == room_key,
                RoomJoinAttempt.client_key == client_key,
                RoomJoinAttempt.succeeded.is_(False),
            )
        )
        session.add(
            RoomJoinAttempt(
                room_key=room_key,
                client_key=client_key,
                succeeded=True,
                attempted_at=now,
            )
        )
        # Ensure UUID has hex letters a-f to avoid SQLite NUMERIC affinity quirk (docs/13)
        raw_hex = uuid.uuid4().hex
        safe_uid = uuid.UUID("a" + raw_hex[1:31] + "f")
        safe_sid = uuid.UUID("b" + uuid.uuid4().hex[1:31] + "e")
        user = User(id=safe_uid, role="MEMBER")
        session.add(user)
        await session.commit()

        raw_token = generate_room_session_token(body.display_name or "member")
        session.add(
            RoomSession(
                id=safe_sid,
                room_id=rid,
                user_id=safe_uid,
                role="MEMBER",
                token_hash=hash_room_session_token(raw_token),
            )
        )
        await session.commit()
        return {
            "access_token": raw_token,
            "token_type": "bearer",
            "room_id": room_key,
            "user_id": str(safe_uid),
            "role": "MEMBER",
        }

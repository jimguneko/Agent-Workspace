"""POST /api/v1/broadcasts — Remote Mode (doc 03 §1).

RBAC: Admin / Moderator only (enforced by require_role AND by
validate_broadcast, so a router misconfiguration alone cannot open it).
Rate limit: 1 broadcast / 60 s per room, checked against the DB
(MAX(created_at) for the room). Fan-out itself lives in
broadcast_service.create_broadcast; ``deliver`` here is the seam
where the real per-agent adapter dispatch is plugged in.
"""
from __future__ import annotations

from datetime import datetime, timezone
from uuid import UUID

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.core.broadcast_rules import BroadcastValidationError, MAX_BROADCAST_CHARS
from app.core.security import require_role
from app.models.broadcast import Broadcast
from app.services.broadcast_service import create_broadcast

router = APIRouter(prefix="/api/v1/broadcasts", tags=["broadcasts"])


class BroadcastRequest(BaseModel):
    room_id: UUID
    body: str = Field(max_length=MAX_BROADCAST_CHARS)
    agent_ids: list[UUID]


class BroadcastRecipientOut(BaseModel):
    agent_id: str
    status: str
    error: str | None = None
    delivered_at: str | None = None


class BroadcastOut(BaseModel):
    id: str
    room_id: str
    recipients: list[BroadcastRecipientOut]


def get_db():  # replaced by the real session dependency in main.py
    raise NotImplementedError("Wire get_db to the app's session factory")


async def _deliver_placeholder(agent_id, body: str) -> bool:
    """Seam: replace with the per-agent adapter dispatch.
    Must return False (not raise) on adapter failure so one agent
    cannot fail the whole broadcast."""
    return False


@router.post("", response_model=BroadcastOut, status_code=201)
async def create_broadcast_endpoint(
    req: BroadcastRequest,
    user: dict = Depends(require_role("ADMIN", "MODERATOR")),
    db: Session = Depends(get_db),
):
    last = db.execute(
        select(func.max(Broadcast.created_at)).where(Broadcast.room_id == req.room_id)
    ).scalar_one_or_none()
    seconds_since_last = (
        (datetime.now(timezone.utc) - last).total_seconds() if last else None
    )
    try:
        result = await create_broadcast(
            db=db, room_id=req.room_id, sender_id=str(user["id"]),
            sender_role=user["role"], body=req.body,
            agent_ids=[str(a) for a in req.agent_ids],
            seconds_since_last=seconds_since_last,
            deliver=_deliver_placeholder,
        )
    except BroadcastValidationError as e:
        raise HTTPException(status_code=429 if "rate-limited" in str(e) else 400,
                            detail=str(e))
    return result

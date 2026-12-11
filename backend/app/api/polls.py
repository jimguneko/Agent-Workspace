"""Polls API (v1.2, Group B item 11).

Default-deny: every endpoint requires authentication via
``get_current_user`` (human) or ``get_current_agent`` (agent token
for the agent-vote endpoint only).

- POST /api/v1/rooms/{room_id}/polls   create (question + 2–5 options,
  optional closes_at)
- GET  /api/v1/rooms/{room_id}/polls   list (each with its live tally)
- GET  /api/v1/polls/{poll_id}         one poll + tally + votes
- POST /api/v1/polls/{poll_id}/vote    human vote (one per human,
  changeable until close; 409 when closed)
- POST /api/v1/polls/{poll_id}/agent-vote  agent vote (aw_... token;
  the voter must be the token's own agent id; body may carry either
  option_index or a raw "VOTE:<n>" reply text — both are validated,
  never invented)
- POST /api/v1/polls/{poll_id}/close   Admin/Moderator only; after
  close the poll is read-only.

Votes store counts only (voter id + option index); no message or
token text is ever recorded.
"""
from __future__ import annotations

import uuid
from datetime import datetime, timezone

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, Field
from sqlalchemy import select

from app.core.poll_rules import (
    is_closed, parse_vote_index, tally, validate_poll, validate_vote_option,
)
from app.core.security import get_current_user, require_role
from app.models.core import Room
from app.models.polls import Poll, PollVote

router = APIRouter(prefix="/api/v1")

_session_factory = None  # wired by the app: callable() -> AsyncSession


def set_session_factory(factory) -> None:
    global _session_factory
    _session_factory = factory


async def get_current_agent(user: dict = Depends(get_current_user)) -> dict:
    """Agent identity (same rule as office.py): the caller's token must
    be an aw_... agent token. Human session tokens are rejected here."""
    if user.get("kind") != "agent":
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN,
                            detail="Agent token required")
    return user


def _require_session():
    if _session_factory is None:
        raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                            detail="Database not wired")
    return _session_factory()


# ---------------------------------------------------------------------------
# Schemas
# ---------------------------------------------------------------------------

class CreatePollRequest(BaseModel):
    question: str = Field(max_length=500)
    # No min/max length here on purpose: app/core/poll_rules.py
    # validates the option count and returns 400 (not pydantic 422).
    options: list[str]
    closes_at: datetime | None = None


class VoteRequest(BaseModel):
    option_index: int


class AgentVoteRequest(BaseModel):
    option_index: int | None = None
    reply_text: str | None = None  # raw "VOTE:<n>" adapter reply


# ---------------------------------------------------------------------------
# Serializers
# ---------------------------------------------------------------------------

def _poll_out(poll: Poll, votes) -> dict:
    now = datetime.now(timezone.utc)
    closed = is_closed(poll.status, poll.closes_at, now)
    return {
        "id": str(poll.id), "room_id": str(poll.room_id),
        "question": poll.question, "options": list(poll.options or []),
        "created_by_id": str(poll.created_by_id),
        "closes_at": poll.closes_at.isoformat() if poll.closes_at else None,
        "status": "closed" if closed else poll.status,
        "created_at": poll.created_at.isoformat() if poll.created_at else None,
        "tally": tally(votes, len(poll.options or [])),
        "votes": [
            {"voter_id": str(v.voter_id), "voter_type": v.voter_type,
             "option_index": v.option_index,
             "voted_at": v.voted_at.isoformat() if v.voted_at else None}
            for v in votes
        ],
    }


async def _get_room_or_404(session, room_id: uuid.UUID) -> Room:
    result = await session.execute(select(Room).where(Room.id == room_id))
    room = result.scalars().first()
    if room is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Room not found")
    return room


async def _get_poll_or_404(session, poll_id: uuid.UUID) -> Poll:
    result = await session.execute(select(Poll).where(Poll.id == poll_id))
    poll = result.scalars().first()
    if poll is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Poll not found")
    return poll


async def _votes_for(session, poll_id: uuid.UUID):
    result = await session.execute(
        select(PollVote).where(PollVote.poll_id == poll_id)
        .order_by(PollVote.voted_at.asc()))
    return result.scalars().all()


async def _upsert_vote(session, poll: Poll, voter_id: uuid.UUID,
                       voter_type: str, option_index: int) -> PollVote:
    """One vote per voter: INSERT or replace the existing row."""
    result = await session.execute(
        select(PollVote).where(
            PollVote.poll_id == poll.id, PollVote.voter_id == voter_id))
    existing = result.scalars().first()
    if existing is None:
        row = PollVote(poll_id=poll.id, voter_id=voter_id,
                       voter_type=voter_type, option_index=option_index)
        session.add(row)
        return row
    existing.option_index = option_index
    existing.voter_type = voter_type
    return existing


# ---------------------------------------------------------------------------
# Endpoints
# ---------------------------------------------------------------------------

@router.post("/rooms/{room_id}/polls", status_code=status.HTTP_201_CREATED)
async def create_poll(room_id: uuid.UUID, body: CreatePollRequest,
                      user: dict = Depends(get_current_user)):
    ok, reason = validate_poll(body.question, body.options, body.closes_at)
    if not ok:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=reason)
    session = _require_session()
    async with session:
        await _get_room_or_404(session, room_id)
        poll = Poll(
            room_id=room_id, question=body.question.strip(),
            options=[o.strip() for o in body.options if o.strip()],
            created_by_id=uuid.UUID(str(user["id"])),
            closes_at=body.closes_at, status="open",
        )
        session.add(poll)
        await session.commit()
        return _poll_out(poll, [])


@router.get("/rooms/{room_id}/polls")
async def list_polls(room_id: uuid.UUID, user: dict = Depends(get_current_user)):
    session = _require_session()
    async with session:
        await _get_room_or_404(session, room_id)
        result = await session.execute(
            select(Poll).where(Poll.room_id == room_id)
            .order_by(Poll.created_at.desc()))
        out = []
        for poll in result.scalars().all():
            out.append(_poll_out(poll, await _votes_for(session, poll.id)))
        return out


@router.get("/polls/{poll_id}")
async def get_poll(poll_id: uuid.UUID, user: dict = Depends(get_current_user)):
    session = _require_session()
    async with session:
        poll = await _get_poll_or_404(session, poll_id)
        return _poll_out(poll, await _votes_for(session, poll.id))


@router.post("/polls/{poll_id}/vote")
async def vote(poll_id: uuid.UUID, body: VoteRequest,
               user: dict = Depends(get_current_user)):
    session = _require_session()
    async with session:
        poll = await _get_poll_or_404(session, poll_id)
        if is_closed(poll.status, poll.closes_at):
            raise HTTPException(status_code=status.HTTP_409_CONFLICT,
                                detail="Poll is closed")
        ok, reason = validate_vote_option(body.option_index, len(poll.options or []))
        if not ok:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=reason)
        row = await _upsert_vote(session, poll, uuid.UUID(str(user["id"])),
                                 "human", body.option_index)
        await session.commit()
        return {"poll_id": str(poll.id), "voter_id": str(row.voter_id),
                "option_index": row.option_index, "voted": True}


@router.post("/polls/{poll_id}/agent-vote")
async def agent_vote(poll_id: uuid.UUID, body: AgentVoteRequest,
                     agent: dict = Depends(get_current_agent)):
    """An agent votes with its own aw_... token. Either an explicit
    option_index or a raw "VOTE:<n>" adapter reply; a reply without a
    valid VOTE is 400 and records nothing — never an invented vote."""
    option_index = body.option_index
    session = _require_session()
    async with session:
        poll = await _get_poll_or_404(session, poll_id)
        if is_closed(poll.status, poll.closes_at):
            raise HTTPException(status_code=status.HTTP_409_CONFLICT,
                                detail="Poll is closed")
        if option_index is None:
            option_index = parse_vote_index(body.reply_text or "", len(poll.options or []))
            if option_index is None:
                raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST,
                                    detail="No valid VOTE:<number> in reply")
        ok, reason = validate_vote_option(option_index, len(poll.options or []))
        if not ok:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=reason)
        row = await _upsert_vote(session, poll, uuid.UUID(str(agent["id"])),
                                 "agent", option_index)
        await session.commit()
        return {"poll_id": str(poll.id), "voter_id": str(row.voter_id),
                "option_index": row.option_index, "voted": True}


@router.post("/polls/{poll_id}/close")
async def close_poll(poll_id: uuid.UUID,
                     user: dict = Depends(require_role("ADMIN", "MODERATOR"))):
    session = _require_session()
    async with session:
        poll = await _get_poll_or_404(session, poll_id)
        poll.status = "closed"
        await session.commit()
        return {"poll_id": str(poll.id), "status": "closed"}


def register_polls_router(app) -> None:
    """Call from the app lifespan (same pattern as office.register_office_routers)."""
    app.include_router(router)

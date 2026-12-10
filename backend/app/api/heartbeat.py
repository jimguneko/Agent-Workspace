"""POST /api/v1/agents/{id}/heartbeat — Keep-Alive (doc 03 §3).

Updates agents.last_seen_at only. The request body carries the agent
id and nothing else — no API key, no message text. Idle > 30 min
without a heartbeat is reported as status "away" by the status
endpoint / Monitor (see broadcast_rules.is_away).
"""
from __future__ import annotations

from datetime import datetime, timezone
from uuid import UUID

from fastapi import APIRouter, Depends
from pydantic import BaseModel
from sqlalchemy import text
from sqlalchemy.orm import Session

from app.core.broadcast_rules import is_away
from app.core.security import get_current_user

router = APIRouter(tags=["heartbeat"])


class HeartbeatOut(BaseModel):
    agent_id: str
    status: str  # "ok"
    last_seen_at: str


def get_db():  # replaced by the real session dependency in main.py
    raise NotImplementedError("Wire get_db to the app's session factory")


@router.post("/api/v1/agents/{agent_id}/heartbeat", response_model=HeartbeatOut)
async def heartbeat(agent_id: UUID,
                    user: dict = Depends(get_current_user),
                    db: Session = Depends(get_db)):
    now = datetime.now(timezone.utc)
    # Agents table is defined in the full app; update last_seen_at via
    # a raw SQL update so this module does not depend on that model.
    db.execute(
        text("UPDATE agents SET last_seen_at = :now WHERE id = :id"),
        {"now": now, "id": agent_id},
    )
    db.commit()
    return HeartbeatOut(agent_id=str(agent_id), status="ok",
                        last_seen_at=now.isoformat())


def agent_status(last_seen_at: datetime | None, now: datetime | None = None) -> str:
    """Derived status for Monitor: 'away' when idle > 30 min."""
    now = now or datetime.now(timezone.utc)
    last = last_seen_at.timestamp() if last_seen_at else None
    return "away" if is_away(last, now.timestamp()) else "idle"

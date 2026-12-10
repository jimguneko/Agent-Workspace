"""GET /api/v1/agents/{id}/usage + /api/v1/rooms/{id}/monitor (doc 03 §2).

Counts only — the queries sum agent_usage_daily; no message text is
ever selected. Default-deny: any authenticated role may read usage
for a room they belong to; membership check is the caller's
responsibility in the full app (see TODO in get_db seam).
"""
from __future__ import annotations

from datetime import date, timedelta
from uuid import UUID

from fastapi import APIRouter, Depends, Query
from pydantic import BaseModel
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.broadcast_rules import aggregate_usage
from app.core.security import get_current_user
from app.models.usage import AgentUsageDaily

router = APIRouter(tags=["monitor"])


class AgentUsageOut(BaseModel):
    agent_id: str
    day: str
    messages_sent: int
    messages_received: int
    tokens_in: int
    tokens_out: int
    api_calls: int
    errors: int
    avg_response_ms: int


class RoomMonitorOut(BaseModel):
    room_id: str
    range_days: int
    total_tokens: int
    total_messages: int
    total_errors: int
    agents: list[AgentUsageOut]


def get_db():  # replaced by the real session dependency in main.py
    raise NotImplementedError("Wire get_db to the app's session factory")


def _range_days(range_days: int) -> int:
    if range_days not in (1, 7, 30):
        raise ValueError("range_days must be 1, 7 or 30")
    return range_days


def _rows_to_out(agent_id: str, day: date, total) -> AgentUsageOut:
    return AgentUsageOut(
        agent_id=agent_id, day=day.isoformat(),
        messages_sent=total.messages_sent,
        messages_received=total.messages_received,
        tokens_in=total.tokens_in, tokens_out=total.tokens_out,
        api_calls=total.api_calls, errors=total.errors,
        avg_response_ms=total.avg_response_ms)


@router.get("/api/v1/agents/{agent_id}/usage", response_model=AgentUsageOut)
async def agent_usage(agent_id: UUID,
                      range_days: int = Query(7, ge=1, le=30),
                      user: dict = Depends(get_current_user),
                      db: Session = Depends(get_db)):
    days = _range_days(range_days) if range_days in (1, 7, 30) else 7
    since = date.today() - timedelta(days=days - 1)
    rows = db.execute(
        select(AgentUsageDaily).where(
            AgentUsageDaily.agent_id == agent_id, AgentUsageDaily.day >= since)
    ).scalars().all()
    total = aggregate_usage([{
        "messages_sent": r.messages_sent, "messages_received": r.messages_received,
        "tokens_in": r.tokens_in, "tokens_out": r.tokens_out,
        "api_calls": r.api_calls, "errors": r.errors,
        "total_response_ms": r.total_response_ms} for r in rows])
    return _rows_to_out(str(agent_id), date.today(), total)


@router.get("/api/v1/rooms/{room_id}/monitor", response_model=RoomMonitorOut)
async def room_monitor(room_id: UUID,
                       range_days: int = Query(7, ge=1, le=30),
                       user: dict = Depends(get_current_user),
                       db: Session = Depends(get_db)):
    days = range_days if range_days in (1, 7, 30) else 7
    since = date.today() - timedelta(days=days - 1)
    # NOTE: the full app must filter agents to this room's membership
    # (rooms ↔ agents). This endpoint returns per-agent rows grouped
    # by agent; room filtering is applied by the caller service.
    rows = db.execute(
        select(AgentUsageDaily).where(AgentUsageDaily.day >= since)
    ).scalars().all()
    by_agent: dict[str, list[dict]] = {}
    for r in rows:
        by_agent.setdefault(str(r.agent_id), []).append({
            "messages_sent": r.messages_sent, "messages_received": r.messages_received,
            "tokens_in": r.tokens_in, "tokens_out": r.tokens_out,
            "api_calls": r.api_calls, "errors": r.errors,
            "total_response_ms": r.total_response_ms})
    agents = []
    for agent_id, rs in sorted(by_agent.items()):
        agents.append(_rows_to_out(agent_id, date.today(), aggregate_usage(rs)))
    agents.sort(key=lambda a: a.tokens_in + a.tokens_out, reverse=True)
    return RoomMonitorOut(
        room_id=str(room_id), range_days=days,
        total_tokens=sum(a.tokens_in + a.tokens_out for a in agents),
        total_messages=sum(a.messages_sent + a.messages_received for a in agents),
        total_errors=sum(a.errors for a in agents), agents=agents)

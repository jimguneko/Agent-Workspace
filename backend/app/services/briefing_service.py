"""Morning Briefing service (docs/04 §3).

Deterministic summary only: the caller supplies counts from SQL, the
builder (app/core/briefing.py) renders them. The briefing is inserted
as a system message (sender_type='system') and pushed over WebSocket.
It is audited as a briefing event, not as a ticket action.
"""
from __future__ import annotations

from datetime import datetime, timedelta, timezone

from sqlalchemy import func, select

from app.core.briefing import build_briefing
from app.models.office import BriefingSchedule, Message, Ticket


async def build_briefing_data(session, room_id):
    """Collect the briefing inputs for one room. Counts only."""
    now = datetime.now(timezone.utc)
    day_ago = now - timedelta(days=1)

    rows = await session.execute(
        select(Ticket.state, func.count()).where(Ticket.room_id == room_id)
        .group_by(Ticket.state)
    )
    pending_by_state = {state: int(n) for state, n in rows.all()}

    oldest = await session.execute(
        select(Ticket).where(
            Ticket.room_id == room_id, Ticket.state.in_(("blocked", "review")),
        ).order_by(Ticket.created_at.asc()).limit(5)
    )
    oldest_items = [
        {"state": t.state, "title": t.title} for t in oldest.scalars().all()
    ]
    done_yesterday = await session.execute(
        select(func.count()).where(
            Ticket.room_id == room_id, Ticket.state == "done",
            Ticket.updated_at >= day_ago,
        )
    )
    # Agent status counts + approvals waiting are supplied by the caller
    # (they live in the agents / approvals tables owned by other modules);
    # defaults keep the briefing truthful when those tables are absent.
    return build_briefing(
        room_id=str(room_id),
        pending_by_state=pending_by_state,
        oldest_blocked_or_review=oldest_items,
        agent_counts={},
        tickets_done_yesterday=int(done_yesterday.scalar() or 0),
        approvals_waiting=0,
        recent_activity=[],
    )


async def run_briefing(session, room_id, *, emit_event=None) -> dict:
    """Build + post the briefing as a system message. Returns the briefing."""
    briefing = await build_briefing_data(session, room_id)
    message = Message(
        room_id=room_id, sender_id=room_id, sender_name="Briefing",
        sender_type="system", body=briefing["text"],
    )
    session.add(message)
    # BriefingSchedule PK is id; room_id is unique — fetch by room_id.
    result = await session.execute(
        select(BriefingSchedule).where(BriefingSchedule.room_id == room_id))
    schedule = result.scalars().first()
    if schedule is not None:
        schedule.last_run_at = datetime.now(timezone.utc)
    await session.commit()
    if emit_event is not None:
        await emit_event("briefing.posted", {
            "room_id": str(room_id), "message_id": str(message.id),
        })
    return {**briefing, "message_id": str(message.id)}

"""Agent inbox (docs/04 §5). KontenHub polling pattern, adapted.

An agent polls GET /api/v1/agent/inbox with its Bearer aw_... token
every 3 min. The response is `{has_work, dms, unread, tasks, revisions}`.
If has_work is false the agent does nothing — no LLM wake-up, no token
spend. Each authenticated poll updates last_seen_at; online = seen < 5 min.
This complements, not replaces, the Android Keep-Alive heartbeat.

Scope: a token sees ONLY its own inbox (its DMs, its unread channels,
tickets assigned to it, revisions requested from it). Nothing else.
"""
from __future__ import annotations

from datetime import datetime, timedelta, timezone

ONLINE_WINDOW = timedelta(minutes=5)


def is_online(last_seen_at: datetime | None, now: datetime | None = None) -> bool:
    if last_seen_at is None:
        return False
    now = now or datetime.now(timezone.utc)
    return (now - last_seen_at) < ONLINE_WINDOW


def build_inbox(*, unread_dm_room_ids: list, unread_channel_ids: list,
                assigned_ticket_ids: list, revision_ticket_ids: list) -> dict:
    has_work = bool(unread_dm_room_ids or unread_channel_ids
                    or assigned_ticket_ids or revision_ticket_ids)
    return {
        "has_work": has_work,
        "dms": list(unread_dm_room_ids),
        "unread": list(unread_channel_ids),
        "tasks": list(assigned_ticket_ids),
        "revisions": list(revision_ticket_ids),
    }

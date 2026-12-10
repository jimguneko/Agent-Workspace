"""Broadcast fan-out service (Remote Mode, doc 03 §1).

Same contract as the Android BroadcastUseCase: validate (RBAC, length,
recipients, 60 s rate limit), persist one row per recipient, fan out
per-agent with a timeout, and never let one agent's failure fail the
others. Delivery is reported per recipient; the caller broadcasts
WebSocket ``broadcast.delivered / broadcast.failed`` events.
"""
from __future__ import annotations

import asyncio
from datetime import datetime, timezone

from app.core.broadcast_rules import (
    BroadcastValidationError,
    validate_broadcast,
)

# Per-agent fan-out timeout (seconds). Mirrors Android 30 s.
PER_AGENT_TIMEOUT_SECONDS = 30


async def create_broadcast(*, db, room_id, sender_id: str, sender_role: str,
                           body: str, agent_ids: list[str],
                           seconds_since_last: float | None,
                           deliver) -> dict:
    """Persist + fan out. ``deliver(agent_id, body)`` is the adapter call
    (async, returns True on success). Returns the broadcast dict with
    per-recipient statuses."""
    from app.models.broadcast import Broadcast, BroadcastRecipient

    trimmed = validate_broadcast(
        role=sender_role, body=body, agent_ids=list(dict.fromkeys(agent_ids)),
        seconds_since_last_broadcast=seconds_since_last)
    recipients = list(dict.fromkeys(agent_ids))

    broadcast = Broadcast(room_id=room_id, sender_id=sender_id, body=trimmed)
    db.add(broadcast)
    db.flush()  # assign broadcast.id

    results = []
    for agent_id in recipients:
        recipient = BroadcastRecipient(
            broadcast_id=broadcast.id, agent_id=agent_id, status="queued")
        db.add(recipient)
        try:
            ok = await asyncio.wait_for(deliver(agent_id, trimmed),
                                        timeout=PER_AGENT_TIMEOUT_SECONDS)
            recipient.status = "sent" if ok else "failed"
            if not ok:
                recipient.error = "adapter_error"
            else:
                recipient.delivered_at = datetime.now(timezone.utc)
        except asyncio.TimeoutError:
            recipient.status = "failed"
            recipient.error = "timeout"
        except Exception:  # never leak exception detail into the DB
            recipient.status = "failed"
            recipient.error = "error"
        results.append({"agent_id": str(agent_id), "status": recipient.status,
                        "error": recipient.error,
                        "delivered_at": recipient.delivered_at.isoformat()
                        if recipient.delivered_at else None})
    db.commit()
    return {"id": str(broadcast.id), "room_id": str(room_id), "recipients": results}

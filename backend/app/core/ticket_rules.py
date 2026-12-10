"""Ticket state machine + approval + queue rules (docs/04 §2).

Pure functions — no DB, no FastAPI — so they are unit-testable and so
the Android TicketQueueUseCase, the backend worker and the API layer
cannot diverge. The Android side mirrors this file; if a rule changes,
change it here AND in Ticket.kt / TicketQueueUseCase.kt.
"""
from __future__ import annotations

from datetime import datetime, timedelta, timezone

# open -> claimed -> in_progress -> blocked -> review -> done -> stamped
ALLOWED: dict[str, set[str]] = {
    "open": {"claimed", "blocked"},
    "claimed": {"in_progress", "blocked", "open"},
    "in_progress": {"blocked", "review", "open"},
    "blocked": {"claimed", "in_progress", "open"},
    "review": {"done", "in_progress", "blocked"},
    "done": {"stamped", "review"},
    "stamped": set(),  # immutable
}

MAX_ATTEMPTS = 3
# Back-off after failure #n (1-based): 1m, 5m, 15m.
BACKOFF = (timedelta(minutes=1), timedelta(minutes=5), timedelta(minutes=15))


def can_transition(from_state: str, to_state: str) -> bool:
    return to_state in ALLOWED.get(from_state, set())


def can_approve(ticket_assignee_id, approver_id, *, can_self_approve: bool,
                room_requires_approval: bool, room_allows_self_approve: bool) -> bool:
    """4-eyes rule (docs/04 §2.3). Default is strict: no self-approval
    unless the agent may self-approve AND (the room does not require
    approval OR an Admin explicitly enabled self-approve for the room)."""
    if str(ticket_assignee_id) != str(approver_id):
        return True
    if not can_self_approve:
        return False
    return (not room_requires_approval) or room_allows_self_approve


def can_deactivate(requester_is_agent: bool, target_is_room_owner: bool) -> bool:
    """Anti-lockout: an agent may never deactivate the room Owner."""
    return not (requester_is_agent and target_is_room_owner)


def can_queue(state: str, is_queued: bool, *, room_requires_approval: bool,
              is_approved: bool, is_delegated_approver: bool) -> tuple[bool, str]:
    if state not in ("review", "in_progress"):
        return False, f"Only REVIEW or IN_PROGRESS tickets can be queued (state={state})"
    if is_queued:
        return False, "Ticket is already queued"
    if room_requires_approval and not is_approved and not is_delegated_approver:
        return False, "Ticket needs approval before queueing"
    return True, ""


def next_retry_at(attempts: int, now: datetime | None = None) -> datetime:
    """Back-off delay after failure number ``attempts`` (1-based)."""
    now = now or datetime.now(timezone.utc)
    index = min(max(attempts - 1, 0), len(BACKOFF) - 1)
    return now + BACKOFF[index]


def should_retry(attempts: int) -> bool:
    return attempts < MAX_ATTEMPTS

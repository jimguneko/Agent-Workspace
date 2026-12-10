"""Morning Briefing builder (docs/04 §3). Pure + deterministic.

No LLM call, no invented numbers: every figure comes from the inputs.
The renderer must not add numbers. The briefing is posted as a system
message, never attributed to a human, and audited as a briefing event.
"""
from __future__ import annotations

STATES = ("open", "claimed", "in_progress", "blocked", "review", "done", "stamped")


def build_briefing(*, room_id: str, pending_by_state: dict, oldest_blocked_or_review: list,
                   agent_counts: dict, tickets_done_yesterday: int,
                   approvals_waiting: int, recent_activity: list) -> dict:
    """Inputs are counts / short lines supplied by the caller (SQL).
    Returns the briefing text + the structured data behind it."""
    lines = ["☀️ Morning Briefing", "Pending tasks:"]
    for state in STATES:
        lines.append(f"- {state}: {int(pending_by_state.get(state, 0))}")
    if oldest_blocked_or_review:
        lines.append("Oldest blocked / in review:")
        for item in oldest_blocked_or_review[:5]:
            lines.append(f"- [{item['state']}] {item['title']}")
    lines.append("Agents:")
    for status, count in agent_counts.items():
        if count:
            lines.append(f"- {status}: {count}")
    lines.append(f"Tickets done yesterday: {int(tickets_done_yesterday)}")
    lines.append(f"Approvals waiting: {int(approvals_waiting)}")
    if recent_activity:
        lines.append("Recent activity:")
        for line in recent_activity[:10]:
            lines.append(f"- {line}")
    text = "\n".join(lines)
    return {
        "room_id": room_id,
        "text": text,
        "pending_by_state": {s: int(pending_by_state.get(s, 0)) for s in STATES},
        "tickets_done_yesterday": int(tickets_done_yesterday),
        "approvals_waiting": int(approvals_waiting),
    }

"""Pure Broadcast / Monitor / Keep-Alive rules — no FastAPI imports.

Kept dependency-free so the rules can be unit-tested without a server
(see backend/tests/test_broadcast_monitor_keepalive.py) and so the
Android client and the server enforce the *same* limits.
"""
from __future__ import annotations

from dataclasses import dataclass

MAX_BROADCAST_CHARS = 2000
MAX_BROADCAST_RECIPIENTS = 20  # = agent slot limit (v1.2.1)
BROADCAST_MIN_INTERVAL_SECONDS = 60
KEEP_ALIVE_INTERVALS_MINUTES = (0, 15, 30, 60)
IDLE_AWAY_THRESHOLD_SECONDS = 30 * 60  # 30 minutes

BROADCAST_ROLES = {"ADMIN", "MODERATOR"}  # RBAC: only these may broadcast
RECIPIENT_STATUSES = {"queued", "sent", "failed", "acknowledged"}


class BroadcastValidationError(ValueError):
    """Raised for any client-visible broadcast rejection (400/403/429)."""


def validate_broadcast(*, role: str, body: str, agent_ids: list[str],
                        seconds_since_last_broadcast: float | None) -> str:
    """Validate a broadcast request. Returns the trimmed body.

    Raises BroadcastValidationError with a safe message (no key/body leak).
    """
    if role not in BROADCAST_ROLES:
        raise BroadcastValidationError(
            f"Broadcast requires Admin or Moderator, got {role}")
    trimmed = body.strip()
    if not trimmed:
        raise BroadcastValidationError("Broadcast body must not be blank")
    if len(trimmed) > MAX_BROADCAST_CHARS:
        raise BroadcastValidationError(
            f"Broadcast is {len(trimmed)} chars, max {MAX_BROADCAST_CHARS}")
    unique = list(dict.fromkeys(agent_ids))
    if not unique:
        raise BroadcastValidationError("Broadcast needs at least one recipient agent")
    if len(unique) > MAX_BROADCAST_RECIPIENTS:
        raise BroadcastValidationError(
            f"Broadcast has {len(unique)} recipients, max {MAX_BROADCAST_RECIPIENTS}")
    if (seconds_since_last_broadcast is not None
            and seconds_since_last_broadcast < BROADCAST_MIN_INTERVAL_SECONDS):
        wait = int(BROADCAST_MIN_INTERVAL_SECONDS - seconds_since_last_broadcast)
        raise BroadcastValidationError(f"Broadcast rate-limited: wait {wait}s")
    return trimmed


def validate_keep_alive_interval(minutes: int) -> int:
    if minutes not in KEEP_ALIVE_INTERVALS_MINUTES:
        raise ValueError(
            f"Keep-alive interval must be one of {KEEP_ALIVE_INTERVALS_MINUTES}, got {minutes}")
    return minutes


def is_away(last_seen_epoch: float | None, now_epoch: float) -> bool:
    """Idle > 30 min without a heartbeat counts as away (doc 03 §3)."""
    if last_seen_epoch is None:
        return True
    return (now_epoch - last_seen_epoch) > IDLE_AWAY_THRESHOLD_SECONDS


@dataclass
class UsageTotals:
    messages_sent: int = 0
    messages_received: int = 0
    tokens_in: int = 0
    tokens_out: int = 0
    api_calls: int = 0
    errors: int = 0
    total_response_ms: int = 0

    @property
    def total_tokens(self) -> int:
        return self.tokens_in + self.tokens_out

    @property
    def avg_response_ms(self) -> int:
        return self.total_response_ms // self.api_calls if self.api_calls else 0

    @property
    def error_rate(self) -> float:
        return self.errors / self.api_calls if self.api_calls else 0.0


def aggregate_usage(rows: list[dict]) -> UsageTotals:
    """Sum per-day usage rows (counts only) into a range total."""
    total = UsageTotals()
    for r in rows:
        total.messages_sent += int(r.get("messages_sent", 0))
        total.messages_received += int(r.get("messages_received", 0))
        total.tokens_in += int(r.get("tokens_in", 0))
        total.tokens_out += int(r.get("tokens_out", 0))
        total.api_calls += int(r.get("api_calls", 0))
        total.errors += int(r.get("errors", 0))
        total.total_response_ms += int(r.get("total_response_ms", 0))
    return total

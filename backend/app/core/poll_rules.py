"""Pure validation rules for polls (v1.2, Group B item 11).

Mirrors the Android checks in ``domain/model/Poll.kt`` /
``domain/usecase/PollUseCase.kt``. No I/O here — the API layer calls
these and turns a failure into 400/409.
"""
from __future__ import annotations

import re
from datetime import datetime, timezone

MIN_OPTIONS = 2
MAX_OPTIONS = 5
MAX_QUESTION_CHARS = 500

_VOTE_RE = re.compile(r"VOTE:\s*(\d+)", re.IGNORECASE)


def validate_poll(question: str, options, closes_at=None, now=None):
    """Return (ok, reason). ``reason`` is None when ok."""
    if not question or not question.strip():
        return False, "Question must not be blank"
    if len(question) > MAX_QUESTION_CHARS:
        return False, f"Question is too long (max {MAX_QUESTION_CHARS} chars)"
    clean = [o.strip() for o in (options or []) if o and o.strip()]
    if len(clean) < MIN_OPTIONS:
        return False, f"A poll needs at least {MIN_OPTIONS} options"
    if len(clean) > MAX_OPTIONS:
        return False, f"A poll has at most {MAX_OPTIONS} options"
    if closes_at is not None:
        now = now or datetime.now(timezone.utc)
        if closes_at <= now:
            return False, "closes_at must be in the future"
    return True, None


def is_closed(status: str, closes_at, now=None) -> bool:
    """A poll is closed when explicitly closed or past closes_at."""
    if status == "closed":
        return True
    if closes_at is None:
        return False
    now = now or datetime.now(timezone.utc)
    return now >= closes_at


def validate_vote_option(option_index: int, option_count: int):
    """Return (ok, reason)."""
    if option_index < 0 or option_index >= option_count:
        return False, f"option_index must be 0..{option_count - 1}"
    return True, None


def parse_vote_index(text: str, option_count: int):
    """Parse an agent's "VOTE:<n>" reply (n is 1-based). None when invalid."""
    if not text:
        return None
    match = _VOTE_RE.search(text)
    if match is None:
        return None
    n = int(match.group(1))
    if n < 1 or n > option_count:
        return None
    return n - 1


def tally(votes, option_count: int) -> dict:
    """Counts + percent per option from vote rows (dicts or objects)."""
    counts = [0] * option_count
    for vote in votes:
        idx = vote["option_index"] if isinstance(vote, dict) else vote.option_index
        if 0 <= idx < option_count:
            counts[idx] += 1
    total = sum(counts)
    return {
        "counts": counts,
        "total": total,
        "percent": [round(c * 100 / total) if total else 0 for c in counts],
    }

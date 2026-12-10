"""Unit tests for the pure rules (no FastAPI / DB needed).

Run:  python3 -m pytest backend/tests/test_broadcast_monitor_keepalive.py -v
       (or: python3 backend/tests/test_broadcast_monitor_keepalive.py — see __main__ below)
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.core.broadcast_rules import (  # noqa: E402
    BroadcastValidationError,
    aggregate_usage,
    is_away,
    validate_broadcast,
    validate_keep_alive_interval,
)


def test_broadcast_rejects_non_moderator_roles():
    for role in ("MEMBER", "REVIEWER", ""):
        try:
            validate_broadcast(role=role, body="hi", agent_ids=["a1"],
                               seconds_since_last_broadcast=None)
        except BroadcastValidationError:
            continue
        raise AssertionError(f"role {role!r} should have been rejected")


def test_broadcast_allows_admin_and_moderator():
    for role in ("ADMIN", "MODERATOR"):
        assert validate_broadcast(role=role, body="hi", agent_ids=["a1"],
                                  seconds_since_last_broadcast=None) == "hi"


def test_broadcast_limits():
    try:
        validate_broadcast(role="ADMIN", body="x" * 2001, agent_ids=["a1"],
                           seconds_since_last_broadcast=None)
        raise AssertionError("2001 chars should fail")
    except BroadcastValidationError:
        pass
    try:
        validate_broadcast(role="ADMIN", body="hi",
                           agent_ids=[f"a{i}" for i in range(11)],
                           seconds_since_last_broadcast=None)
        raise AssertionError("11 recipients should fail")
    except BroadcastValidationError:
        pass
    try:
        validate_broadcast(role="ADMIN", body="   ", agent_ids=["a1"],
                           seconds_since_last_broadcast=None)
        raise AssertionError("blank body should fail")
    except BroadcastValidationError:
        pass
    try:
        validate_broadcast(role="ADMIN", body="hi", agent_ids=[],
                           seconds_since_last_broadcast=None)
        raise AssertionError("no recipients should fail")
    except BroadcastValidationError:
        pass


def test_broadcast_rate_limit_60s():
    try:
        validate_broadcast(role="ADMIN", body="hi", agent_ids=["a1"],
                           seconds_since_last_broadcast=10)
        raise AssertionError("broadcast 10s after previous should fail")
    except BroadcastValidationError as e:
        assert "wait" in str(e)
    assert validate_broadcast(role="ADMIN", body="hi", agent_ids=["a1"],
                              seconds_since_last_broadcast=61) == "hi"
    assert validate_broadcast(role="ADMIN", body="hi", agent_ids=["a1"],
                              seconds_since_last_broadcast=None) == "hi"


def test_broadcast_deduplicates_recipients_but_still_counts_unique():
    # Duplicate ids in the request must not count twice toward the limit.
    # validate_broadcast itself counts the list it is given, so the
    # service layer dedupes first; here the deduped list of 10 passes.
    assert validate_broadcast(role="ADMIN", body="hi",
                              agent_ids=[f"a{i}" for i in range(10)],
                              seconds_since_last_broadcast=None) == "hi"


def test_keep_alive_intervals():
    for minutes in (0, 15, 30, 60):
        assert validate_keep_alive_interval(minutes) == minutes
    for minutes in (1, 5, 10, 45, 90):
        try:
            validate_keep_alive_interval(minutes)
        except ValueError:
            continue
        raise AssertionError(f"{minutes} should have been rejected")


def test_is_away_threshold_30_min():
    assert is_away(None, 1_000_000) is True
    assert is_away(1_000_000, 1_000_000 + 29 * 60) is False
    assert is_away(1_000_000, 1_000_000 + 31 * 60) is True


def test_aggregate_usage_counts_only():
    total = aggregate_usage([
        {"messages_sent": 2, "tokens_in": 100, "tokens_out": 50,
         "api_calls": 3, "errors": 1, "total_response_ms": 900},
        {"messages_sent": 1, "tokens_in": 10, "tokens_out": 5,
         "api_calls": 1, "errors": 0, "total_response_ms": 100},
    ])
    assert total.total_tokens == 165
    assert total.messages_sent == 3
    assert total.avg_response_ms == 250
    assert total.error_rate == 0.25


if __name__ == "__main__":
    tests = [v for k, v in sorted(globals().items())
             if k.startswith("test_") and callable(v)]
    for t in tests:
        t()
        print(f"PASS {t.__name__}")
    print(f"{len(tests)} tests passed")

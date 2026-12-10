"""Unit tests for the Office pure-logic modules (docs/04).

Stdlib unittest only — no pytest dependency (lightweight principle).
Run:  python -m unittest discover -s backend/tests -v
from the repo root, or:  python -m unittest tests.test_office_rules
from backend/ (see run note in docs/05).
"""
import sys
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path

# Make `app.*` importable whether run from repo root or from backend/.
BACKEND = Path(__file__).resolve().parents[1]
if str(BACKEND) not in sys.path:
    sys.path.insert(0, str(BACKEND))

from app.core import agent_tokens, briefing, knowledge, ticket_rules  # noqa: E402
from app.services.inbox_service import build_inbox, is_online  # noqa: E402


class TestTicketRules(unittest.TestCase):
    def test_state_machine(self):
        self.assertTrue(ticket_rules.can_transition("open", "claimed"))
        self.assertTrue(ticket_rules.can_transition("review", "done"))
        self.assertFalse(ticket_rules.can_transition("open", "done"))
        self.assertFalse(ticket_rules.can_transition("stamped", "open"))
        self.assertFalse(ticket_rules.can_transition("done", "in_progress"))

    def test_four_eyes_default_strict(self):
        # Another approver: always allowed.
        self.assertTrue(ticket_rules.can_approve(
            "agent-a", "agent-b", can_self_approve=False,
            room_requires_approval=True, room_allows_self_approve=False))
        # Self-approval, default flags: denied.
        self.assertFalse(ticket_rules.can_approve(
            "agent-a", "agent-a", can_self_approve=False,
            room_requires_approval=True, room_allows_self_approve=False))
        # Self-approve allowed only when room does not require approval...
        self.assertTrue(ticket_rules.can_approve(
            "agent-a", "agent-a", can_self_approve=True,
            room_requires_approval=False, room_allows_self_approve=False))
        # ...or an Admin explicitly enabled it for the room.
        self.assertTrue(ticket_rules.can_approve(
            "agent-a", "agent-a", can_self_approve=True,
            room_requires_approval=True, room_allows_self_approve=True))

    def test_anti_lockout(self):
        self.assertFalse(ticket_rules.can_deactivate(True, True))
        self.assertTrue(ticket_rules.can_deactivate(True, False))
        self.assertTrue(ticket_rules.can_deactivate(False, True))

    def test_queue_requires_review_or_in_progress(self):
        ok, _ = ticket_rules.can_queue(
            "review", False, room_requires_approval=False,
            is_approved=False, is_delegated_approver=False)
        self.assertTrue(ok)
        ok, _ = ticket_rules.can_queue(
            "open", False, room_requires_approval=False,
            is_approved=False, is_delegated_approver=False)
        self.assertFalse(ok)

    def test_queue_needs_approval_when_required(self):
        ok, reason = ticket_rules.can_queue(
            "review", False, room_requires_approval=True,
            is_approved=False, is_delegated_approver=False)
        self.assertFalse(ok)
        self.assertIn("approval", reason)

    def test_backoff_and_retry_limit(self):
        now = datetime(2026, 12, 11, 1, 0, tzinfo=timezone.utc)
        self.assertEqual(ticket_rules.next_retry_at(1, now), now + timedelta(minutes=1))
        self.assertEqual(ticket_rules.next_retry_at(2, now), now + timedelta(minutes=5))
        self.assertEqual(ticket_rules.next_retry_at(3, now), now + timedelta(minutes=15))
        self.assertTrue(ticket_rules.should_retry(2))
        self.assertFalse(ticket_rules.should_retry(3))  # max 3 attempts total


class TestBriefing(unittest.TestCase):
    def test_deterministic_render(self):
        b = briefing.build_briefing(
            room_id="r1", pending_by_state={"open": 2, "blocked": 1},
            oldest_blocked_or_review=[{"state": "blocked", "title": "Fix login"}],
            agent_counts={"online": 2}, tickets_done_yesterday=3,
            approvals_waiting=1, recent_activity=["ticket t1 done"])
        self.assertIn("- open: 2", b["text"])
        self.assertIn("- blocked: 1", b["text"])
        self.assertIn("Fix login", b["text"])
        self.assertIn("Tickets done yesterday: 3", b["text"])
        self.assertIn("Approvals waiting: 1", b["text"])
        self.assertEqual(b["pending_by_state"]["review"], 0)  # missing state -> 0


class TestKnowledge(unittest.TestCase):
    def test_injection_order_and_cap(self):
        ctx, ids = knowledge.build_context(
            room_knowledge=[{"id": "k1", "body_md": "Room rule", "allow_ai_read": True,
                             "updated_at": "2026-12-11"}],
            notebook_entries=[{"id": "n1", "body_md": "Notebook", "allow_ai_read": True}],
            role_prompt="You are a reviewer.", user_message="Hello")
        self.assertLess(ctx.index("Room knowledge"), ctx.index("Notebook"))
        self.assertLess(ctx.index("Notebook"), ctx.index("Role"))
        self.assertLess(ctx.index("Role"), ctx.index("User"))
        self.assertEqual(ids, ["k1", "n1"])

    def test_ai_append_guard(self):
        ok, _ = knowledge.ai_append_allowed({"allow_ai_append": False, "allow_ai_read": True})
        self.assertFalse(ok)
        ok, _ = knowledge.ai_append_allowed({"allow_ai_append": True, "allow_ai_read": True})
        self.assertTrue(ok)
        self.assertEqual(knowledge.ai_append("Old.", "New."), "Old.\n\nNew.")


class TestAgentTokens(unittest.TestCase):
    def test_format_and_verify(self):
        token = agent_tokens.generate_token("Kurator Bot")
        self.assertTrue(token.startswith("aw_kurator-bot_"))
        self.assertEqual(len(token.rsplit("_", 1)[1]), 32)
        hashed = agent_tokens.hash_token(token)
        self.assertNotIn(token, hashed)
        self.assertTrue(agent_tokens.verify_token(token, hashed))
        self.assertFalse(agent_tokens.verify_token(token + "x", hashed))
        self.assertFalse(agent_tokens.verify_token("kh_user_abc", hashed))

    def test_webhook_signature(self):
        sig = agent_tokens.webhook_signature("secret", b'{"a":1}')
        self.assertTrue(agent_tokens.verify_webhook_signature("secret", b'{"a":1}', sig))
        self.assertFalse(agent_tokens.verify_webhook_signature("secret", b'{"a":2}', sig))


class TestInbox(unittest.TestCase):
    def test_has_work(self):
        inbox = build_inbox(unread_dm_room_ids=[], unread_channel_ids=[],
                            assigned_ticket_ids=[], revision_ticket_ids=[])
        self.assertFalse(inbox["has_work"])
        inbox = build_inbox(unread_dm_room_ids=["dm1"], unread_channel_ids=[],
                            assigned_ticket_ids=[], revision_ticket_ids=[])
        self.assertTrue(inbox["has_work"])
        self.assertEqual(inbox["dms"], ["dm1"])

    def test_online_window(self):
        now = datetime.now(timezone.utc)
        self.assertTrue(is_online(now - timedelta(minutes=4), now))
        self.assertFalse(is_online(now - timedelta(minutes=5), now))
        self.assertFalse(is_online(None, now))


if __name__ == "__main__":
    unittest.main()

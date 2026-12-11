"""Polls API + pure rules tests (v1.2, Group B item 11).

Covers the six new endpoints (POST/GET /rooms/{id}/polls,
GET /polls/{id}, POST .../vote, POST .../agent-vote, POST .../close)
and the pure validation in app/core/poll_rules.py:
- default-deny: 401 without a token on every new endpoint,
- 404 on an unknown room / poll,
- 400 on a bad create (1 option, 6 options, blank question),
  an out-of-range vote, and an agent reply without a valid VOTE,
- human vote: one vote per human, changeable until close (the tally
  stays at 1 vote for that voter, the option moves),
- agent vote: aw_... token only (human token is 403), the voter is
  always the token's own agent id; both option_index and a raw
  "VOTE:<n>" reply work,
- close: 403 for a MEMBER, 200 for ADMIN; after close, human and
  agent votes are 409 (read-only),
- tally: counts + percent, live in GET responses.

Run:  PYTHONPATH=backend python -m unittest discover -s backend/tests -v
Requires: fastapi, sqlalchemy[asyncio], aiosqlite, argon2-cffi, httpx.

Same shared-DB pattern as test_approvers.py: this module uses the
same /tmp/aw-test-wiring.db path (the app engine is bound to
DATABASE_URL at import); setUpClass deletes + recreates it, so the
other modules' setUpClass starts clean too. Fixture UUIDs contain
hex letters (a-f): SQLite gives UUID columns NUMERIC affinity, so an
all-digit hex UUID would be stored as an integer and fail to read
back — and a hex ending in "e<digits>" would even parse as
scientific notation (0e5 = 0). Avoid 'e' as the first hex letter
after the zeros too.
"""
import asyncio
import json
import os
import sys
import unittest
import uuid
from datetime import datetime, timedelta, timezone

TEST_DB = "/tmp/aw-test-wiring.db"
os.environ["DATABASE_URL"] = f"sqlite+aiosqlite:///{TEST_DB}"

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from fastapi.testclient import TestClient  # noqa: E402

from app.api import polls  # noqa: E402
from app.core.poll_rules import (  # noqa: E402
    is_closed, parse_vote_index, tally, validate_poll,
)
from app.main import _async_session_factory, app  # noqa: E402
from app.models.core import Agent, Room, User  # noqa: E402

ADMIN_ID = uuid.UUID("00000000-0000-0000-0000-0000000000a1")
MEMBER_ID = uuid.UUID("00000000-0000-0000-0000-0000000000b2")
ROOM_ID = uuid.UUID("00000000-0000-0000-0000-0000000000c3")
AGENT_A = uuid.UUID("00000000-0000-0000-0000-0000000000d4")
AGENT_B = uuid.UUID("00000000-0000-0000-0000-0000000000f5")
UNKNOWN_ROOM = uuid.UUID("00000000-0000-0000-0000-0000000000a9")
UNKNOWN_POLL = uuid.UUID("00000000-0000-0000-0000-0000000000b8")

ADMIN = {"Authorization": "Bearer dev-admin-token"}
MEMBER = {"Authorization": "Bearer dev-member-token"}


async def _insert_fixtures():
    # One row per commit: SQLAlchemy's SQLite insertmanyvalues batching
    # crashes on UUID PKs (sentinel int passed to the UUID processor).
    async with _async_session_factory() as session:
        for row in (
            User(id=ADMIN_ID, role="ADMIN"),
            User(id=MEMBER_ID, role="MEMBER"),
            Room(id=ROOM_ID, name="general"),
            Agent(id=AGENT_A, name="Agent A", provider="OPENAI"),
            Agent(id=AGENT_B, name="Agent B", provider="OPENAI"),
        ):
            session.add(row)
            await session.commit()


class TestPollRules(unittest.TestCase):
    def test_validate_poll(self):
        self.assertEqual(validate_poll("Q?", ["a", "b"]), (True, None))
        ok, _ = validate_poll("Q?", ["only one"])
        self.assertFalse(ok)
        ok, _ = validate_poll("Q?", ["a", "b", "c", "d", "e", "f"])
        self.assertFalse(ok)
        ok, _ = validate_poll("   ", ["a", "b"])
        self.assertFalse(ok)
        past = datetime.now(timezone.utc) - timedelta(hours=1)
        ok, _ = validate_poll("Q?", ["a", "b"], closes_at=past)
        self.assertFalse(ok)

    def test_parse_vote_index(self):
        self.assertEqual(parse_vote_index("VOTE:2", 3), 1)  # 1-based in, 0-based out
        self.assertEqual(parse_vote_index("vote:1", 3), 0)
        self.assertEqual(parse_vote_index("I think VOTE:3 is best", 3), 2)
        self.assertIsNone(parse_vote_index("VOTE:0", 3))
        self.assertIsNone(parse_vote_index("VOTE:4", 3))
        self.assertIsNone(parse_vote_index("Blue looks nice", 3))
        self.assertIsNone(parse_vote_index("", 3))

    def test_tally(self):
        votes = [{"option_index": 0}, {"option_index": 0}, {"option_index": 2}]
        self.assertEqual(tally(votes, 3), {"counts": [2, 0, 1], "total": 3, "percent": [67, 0, 33]})
        self.assertEqual(tally([], 2), {"counts": [0, 0], "total": 0, "percent": [0, 0]})

    def test_is_closed(self):
        self.assertTrue(is_closed("closed", None))
        self.assertFalse(is_closed("open", None))
        past = datetime.now(timezone.utc) - timedelta(minutes=1)
        self.assertTrue(is_closed("open", past))
        future = datetime.now(timezone.utc) + timedelta(hours=1)
        self.assertFalse(is_closed("open", future))


class TestPollsApi(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        os.environ["AW_HUMAN_TOKENS"] = json.dumps({
            "dev-admin-token": {"id": str(ADMIN_ID), "role": "ADMIN"},
            "dev-member-token": {"id": str(MEMBER_ID), "role": "MEMBER"},
        })
        if os.path.exists(TEST_DB):
            os.remove(TEST_DB)
        cls.client = TestClient(app, raise_server_exceptions=False)
        cls.client.__enter__()
        asyncio.run(_insert_fixtures())
        # Issue a real aw_... token for Agent A (the agent-vote tests).
        r = cls.client.post(f"/api/v1/agents/{AGENT_A}/token", headers=ADMIN)
        assert r.status_code == 200, r.text
        cls.agent_a_token = r.json()["token"]
        cls.AGENT_A_AUTH = {"Authorization": f"Bearer {cls.agent_a_token}"}

    @classmethod
    def tearDownClass(cls):
        cls.client.__exit__(None, None, None)
        if os.path.exists(TEST_DB):
            os.remove(TEST_DB)

    def test_router_registered(self):
        self.assertEqual(len(polls.router.routes), 6)

    def test_new_endpoints_401_without_token(self):
        cases = [
            ("POST", f"/api/v1/rooms/{ROOM_ID}/polls", {"question": "Q?", "options": ["a", "b"]}),
            ("GET", f"/api/v1/rooms/{ROOM_ID}/polls", None),
            ("GET", f"/api/v1/polls/{UNKNOWN_POLL}", None),
            ("POST", f"/api/v1/polls/{UNKNOWN_POLL}/vote", {"option_index": 0}),
            ("POST", f"/api/v1/polls/{UNKNOWN_POLL}/agent-vote", {"option_index": 0}),
            ("POST", f"/api/v1/polls/{UNKNOWN_POLL}/close", None),
        ]
        for method, path, body in cases:
            with self.subTest(path=path):
                r = self.client.request(method, path, json=body) if body is not None else self.client.request(method, path)
                self.assertEqual(r.status_code, 401, f"{method} {path} -> {r.status_code}")

    def test_unknown_room_and_poll_404(self):
        r = self.client.post(f"/api/v1/rooms/{UNKNOWN_ROOM}/polls",
                             json={"question": "Q?", "options": ["a", "b"]}, headers=ADMIN)
        self.assertEqual(r.status_code, 404)
        r = self.client.get(f"/api/v1/rooms/{UNKNOWN_ROOM}/polls", headers=ADMIN)
        self.assertEqual(r.status_code, 404)
        r = self.client.get(f"/api/v1/polls/{UNKNOWN_POLL}", headers=ADMIN)
        self.assertEqual(r.status_code, 404)
        r = self.client.post(f"/api/v1/polls/{UNKNOWN_POLL}/vote",
                             json={"option_index": 0}, headers=ADMIN)
        self.assertEqual(r.status_code, 404)

    def test_bad_create_400(self):
        cases = [
            {"question": "Q?", "options": ["only one"]},
            {"question": "Q?", "options": ["a", "b", "c", "d", "e", "f"]},
            {"question": "   ", "options": ["a", "b"]},
        ]
        for body in cases:
            with self.subTest(body=body):
                r = self.client.post(f"/api/v1/rooms/{ROOM_ID}/polls",
                                     json=body, headers=ADMIN)
                self.assertEqual(r.status_code, 400, f"{body} -> {r.status_code}: {r.text}")

    def _create_poll(self, options=("Red", "Blue", "Green")):
        r = self.client.post(f"/api/v1/rooms/{ROOM_ID}/polls",
                             json={"question": "Best color?", "options": list(options)},
                             headers=ADMIN)
        self.assertEqual(r.status_code, 201, r.text)
        return r.json()["id"]

    def test_create_list_get_round_trip(self):
        poll_id = self._create_poll()
        r = self.client.get(f"/api/v1/rooms/{ROOM_ID}/polls", headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        self.assertTrue(any(row["id"] == poll_id for row in r.json()))
        r = self.client.get(f"/api/v1/polls/{poll_id}", headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        body = r.json()
        self.assertEqual(body["question"], "Best color?")
        self.assertEqual(body["options"], ["Red", "Blue", "Green"])
        self.assertEqual(body["status"], "open")
        self.assertEqual(body["tally"], {"counts": [0, 0, 0], "total": 0, "percent": [0, 0, 0]})

    def test_human_vote_once_and_changeable(self):
        poll_id = self._create_poll()
        # Admin votes option 0, member votes option 1: tally [1, 1, 0].
        r = self.client.post(f"/api/v1/polls/{poll_id}/vote",
                             json={"option_index": 0}, headers=ADMIN)
        self.assertEqual(r.status_code, 200, r.text)
        r = self.client.post(f"/api/v1/polls/{poll_id}/vote",
                             json={"option_index": 1}, headers=MEMBER)
        self.assertEqual(r.status_code, 200)
        r = self.client.get(f"/api/v1/polls/{poll_id}", headers=ADMIN)
        self.assertEqual(r.json()["tally"]["counts"], [1, 1, 0])
        self.assertEqual(r.json()["tally"]["total"], 2)
        # Admin changes their vote to option 2: still 2 votes total, now [0, 1, 1].
        r = self.client.post(f"/api/v1/polls/{poll_id}/vote",
                             json={"option_index": 2}, headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        r = self.client.get(f"/api/v1/polls/{poll_id}", headers=ADMIN)
        self.assertEqual(r.json()["tally"], {"counts": [0, 1, 1], "total": 2, "percent": [0, 50, 50]})
        # Out-of-range vote is rejected.
        r = self.client.post(f"/api/v1/polls/{poll_id}/vote",
                             json={"option_index": 3}, headers=ADMIN)
        self.assertEqual(r.status_code, 400)

    def test_agent_vote_via_token(self):
        poll_id = self._create_poll()
        # A human token cannot use the agent-vote endpoint.
        r = self.client.post(f"/api/v1/polls/{poll_id}/agent-vote",
                             json={"option_index": 0}, headers=ADMIN)
        self.assertEqual(r.status_code, 403)
        # Agent A votes via its own token; the voter is always the token's agent.
        r = self.client.post(f"/api/v1/polls/{poll_id}/agent-vote",
                             json={"option_index": 1}, headers=self.AGENT_A_AUTH)
        self.assertEqual(r.status_code, 200, r.text)
        self.assertEqual(r.json()["voter_id"], str(AGENT_A))
        # Agent A changes its vote with a raw "VOTE:3" reply (1-based -> index 2).
        r = self.client.post(f"/api/v1/polls/{poll_id}/agent-vote",
                             json={"reply_text": "VOTE:3"}, headers=self.AGENT_A_AUTH)
        self.assertEqual(r.status_code, 200, r.text)
        self.assertEqual(r.json()["option_index"], 2)
        # A reply without a valid VOTE records nothing.
        r = self.client.post(f"/api/v1/polls/{poll_id}/agent-vote",
                             json={"reply_text": "Blue looks nice"}, headers=self.AGENT_A_AUTH)
        self.assertEqual(r.status_code, 400)
        r = self.client.get(f"/api/v1/polls/{poll_id}", headers=ADMIN)
        self.assertEqual(r.json()["tally"], {"counts": [0, 0, 1], "total": 1, "percent": [0, 0, 100]})
        self.assertEqual(r.json()["votes"][0]["voter_type"], "agent")

    def test_close_read_only(self):
        poll_id = self._create_poll()
        # A MEMBER cannot close; ADMIN can.
        r = self.client.post(f"/api/v1/polls/{poll_id}/close", headers=MEMBER)
        self.assertEqual(r.status_code, 403)
        r = self.client.post(f"/api/v1/polls/{poll_id}/vote",
                             json={"option_index": 0}, headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        r = self.client.post(f"/api/v1/polls/{poll_id}/close", headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        self.assertEqual(r.json()["status"], "closed")
        # After close, human and agent votes are 409 — and the earlier vote stays.
        r = self.client.post(f"/api/v1/polls/{poll_id}/vote",
                             json={"option_index": 1}, headers=MEMBER)
        self.assertEqual(r.status_code, 409)
        r = self.client.post(f"/api/v1/polls/{poll_id}/agent-vote",
                             json={"option_index": 1}, headers=self.AGENT_A_AUTH)
        self.assertEqual(r.status_code, 409)
        r = self.client.get(f"/api/v1/polls/{poll_id}", headers=ADMIN)
        self.assertEqual(r.json()["status"], "closed")
        self.assertEqual(r.json()["tally"]["total"], 1)


if __name__ == "__main__":
    unittest.main()

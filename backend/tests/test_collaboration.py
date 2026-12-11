"""Collaboration runs API + pure rules tests (v1.2, Group B item 5).

Covers the five new endpoints (POST/GET /rooms/{id}/collaborations,
GET /collaborations/{id}, POST .../steps, PATCH /collaborations/{id})
and the pure validation in app/core/collaboration_rules.py:
- default-deny: 401 without a token on every new endpoint,
- 404 on an unknown room / run,
- 400 on a bad mode, out-of-range rounds, blank task, relay with < 2
  agents, review with reviewer == author, failed step without error,
- create/list/get round-trip with steps recorded, PATCH status/summary,
- router is registered on the app (5 routes).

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

TEST_DB = "/tmp/aw-test-wiring.db"
os.environ["DATABASE_URL"] = f"sqlite+aiosqlite:///{TEST_DB}"

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from fastapi.testclient import TestClient  # noqa: E402

from app.api import collaboration  # noqa: E402
from app.core.collaboration_rules import validate_run, validate_step  # noqa: E402
from app.main import _async_session_factory, app  # noqa: E402
from app.models.core import Room, User  # noqa: E402

ADMIN_ID = uuid.UUID("00000000-0000-0000-0000-0000000000a1")
MEMBER_ID = uuid.UUID("00000000-0000-0000-0000-0000000000b2")
ROOM_ID = uuid.UUID("00000000-0000-0000-0000-0000000000c3")
AGENT_A = uuid.UUID("00000000-0000-0000-0000-0000000000d4")
AGENT_B = uuid.UUID("00000000-0000-0000-0000-0000000000f5")
UNKNOWN_ROOM = uuid.UUID("00000000-0000-0000-0000-0000000000a9")
UNKNOWN_RUN = uuid.UUID("00000000-0000-0000-0000-0000000000b8")

ADMIN = {"Authorization": "Bearer dev-admin-token"}


async def _insert_fixtures():
    # One row per commit: SQLAlchemy's SQLite insertmanyvalues batching
    # crashes on UUID PKs (sentinel int passed to the UUID processor).
    async with _async_session_factory() as session:
        for row in (
            User(id=ADMIN_ID, role="ADMIN"),
            User(id=MEMBER_ID, role="MEMBER"),
            Room(id=ROOM_ID, name="general"),
        ):
            session.add(row)
            await session.commit()


class TestCollaborationRules(unittest.TestCase):
    def test_valid_modes(self):
        self.assertEqual(validate_run("commander", "do it", 2, commander_id=AGENT_A), (True, None))
        self.assertEqual(validate_run("a2a_relay", "do it", 1, agent_ids=[AGENT_A, AGENT_B]), (True, None))
        self.assertEqual(validate_run("parallel", "?", 1, agent_ids=[AGENT_A]), (True, None))
        self.assertEqual(validate_run("review", "draft", 1, author_id=AGENT_A, reviewer_id=AGENT_B), (True, None))

    def test_bad_mode_and_task(self):
        ok, _ = validate_run("debate", "do it", 2)
        self.assertFalse(ok)
        ok, _ = validate_run("parallel", "   ", 1, agent_ids=[AGENT_A])
        self.assertFalse(ok)

    def test_rounds_range(self):
        ok, _ = validate_run("commander", "do it", 0, commander_id=AGENT_A)
        self.assertFalse(ok)
        ok, _ = validate_run("commander", "do it", 4, commander_id=AGENT_A)
        self.assertFalse(ok)

    def test_commander_needs_commander(self):
        ok, _ = validate_run("commander", "do it", 2)
        self.assertFalse(ok)

    def test_relay_needs_two_agents(self):
        ok, _ = validate_run("a2a_relay", "do it", 1, agent_ids=[AGENT_A])
        self.assertFalse(ok)

    def test_review_4_eyes(self):
        ok, reason = validate_run("review", "draft", 1, author_id=AGENT_A, reviewer_id=AGENT_A)
        self.assertFalse(ok)
        self.assertIn("differ", reason)

    def test_failed_step_needs_error(self):
        ok, _ = validate_step("failed")
        self.assertFalse(ok)
        self.assertEqual(validate_step("failed", error="no_adapter"), (True, None))
        self.assertEqual(validate_step("done", output="hello"), (True, None))


class TestCollaborationApi(unittest.TestCase):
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

    @classmethod
    def tearDownClass(cls):
        cls.client.__exit__(None, None, None)
        if os.path.exists(TEST_DB):
            os.remove(TEST_DB)

    def test_router_registered(self):
        self.assertEqual(len(collaboration.router.routes), 5)

    def test_new_endpoints_401_without_token(self):
        cases = [
            ("POST", f"/api/v1/rooms/{ROOM_ID}/collaborations",
             {"mode": "parallel", "task": "?", "agent_ids": [str(AGENT_A)]}),
            ("GET", f"/api/v1/rooms/{ROOM_ID}/collaborations", None),
            ("GET", f"/api/v1/collaborations/{UNKNOWN_RUN}", None),
            ("POST", f"/api/v1/collaborations/{UNKNOWN_RUN}/steps",
             {"agent_id": str(AGENT_A), "status": "done", "output": "hi"}),
            ("PATCH", f"/api/v1/collaborations/{UNKNOWN_RUN}", {"status": "done"}),
        ]
        for method, path, body in cases:
            with self.subTest(path=path):
                r = self.client.request(method, path, json=body) if body is not None else self.client.request(method, path)
                self.assertEqual(r.status_code, 401, f"{method} {path} -> {r.status_code}")

    def test_unknown_room_404(self):
        r = self.client.post(f"/api/v1/rooms/{UNKNOWN_ROOM}/collaborations",
                             json={"mode": "parallel", "task": "?", "agent_ids": [str(AGENT_A)]},
                             headers=ADMIN)
        self.assertEqual(r.status_code, 404)
        r = self.client.get(f"/api/v1/rooms/{UNKNOWN_ROOM}/collaborations", headers=ADMIN)
        self.assertEqual(r.status_code, 404)

    def test_bad_requests_400(self):
        cases = [
            {"mode": "debate", "task": "x", "agent_ids": [str(AGENT_A)]},
            {"mode": "parallel", "task": "   ", "agent_ids": [str(AGENT_A)]},
            {"mode": "commander", "task": "x", "rounds": 4, "commander_id": str(AGENT_A)},
            {"mode": "a2a_relay", "task": "x", "agent_ids": [str(AGENT_A)]},
            {"mode": "review", "task": "x", "author_id": str(AGENT_A), "reviewer_id": str(AGENT_A)},
        ]
        for body in cases:
            with self.subTest(body=body):
                r = self.client.post(f"/api/v1/rooms/{ROOM_ID}/collaborations",
                                     json=body, headers=ADMIN)
                self.assertEqual(r.status_code, 400, f"{body} -> {r.status_code}: {r.text}")

    def test_create_list_get_round_trip(self):
        r = self.client.post(f"/api/v1/rooms/{ROOM_ID}/collaborations",
                             json={"mode": "parallel", "task": "Which color?",
                                   "agent_ids": [str(AGENT_A), str(AGENT_B)]},
                             headers=ADMIN)
        self.assertEqual(r.status_code, 201, r.text)
        run_id = r.json()["id"]
        self.assertEqual(r.json()["status"], "running")
        self.assertEqual(r.json()["rounds"], 2)  # default
        r = self.client.get(f"/api/v1/rooms/{ROOM_ID}/collaborations", headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        self.assertTrue(any(row["id"] == run_id for row in r.json()))
        # Record two steps: one real reply, one visible no_adapter failure.
        r = self.client.post(f"/api/v1/collaborations/{run_id}/steps",
                             json={"agent_id": str(AGENT_A), "agent_name": "A",
                                   "label": "reply", "status": "done", "output": "Blue."},
                             headers=ADMIN)
        self.assertEqual(r.status_code, 201, r.text)
        r = self.client.post(f"/api/v1/collaborations/{run_id}/steps",
                             json={"agent_id": str(AGENT_B), "agent_name": "B",
                                   "label": "reply", "status": "failed", "error": "no_adapter"},
                             headers=ADMIN)
        self.assertEqual(r.status_code, 201, r.text)
        # Failed step without an error code is rejected.
        r = self.client.post(f"/api/v1/collaborations/{run_id}/steps",
                             json={"agent_id": str(AGENT_B), "status": "failed"},
                             headers=ADMIN)
        self.assertEqual(r.status_code, 400)
        # Get the run with its steps.
        r = self.client.get(f"/api/v1/collaborations/{run_id}", headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        self.assertEqual(len(r.json()["steps"]), 2)
        self.assertEqual(r.json()["steps"][0]["output"], "Blue.")
        self.assertEqual(r.json()["steps"][1]["error"], "no_adapter")
        # Unknown run is 404 everywhere.
        r = self.client.get(f"/api/v1/collaborations/{UNKNOWN_RUN}", headers=ADMIN)
        self.assertEqual(r.status_code, 404)

    def test_patch_status_and_summary(self):
        r = self.client.post(f"/api/v1/rooms/{ROOM_ID}/collaborations",
                             json={"mode": "commander", "task": "Ship it",
                                   "rounds": 1, "commander_id": str(AGENT_A)},
                             headers=ADMIN)
        self.assertEqual(r.status_code, 201, r.text)
        run_id = r.json()["id"]
        r = self.client.patch(f"/api/v1/collaborations/{run_id}",
                              json={"status": "done", "summary": "Shipped."},
                              headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        self.assertEqual(r.json()["status"], "done")
        self.assertEqual(r.json()["summary"], "Shipped.")
        r = self.client.patch(f"/api/v1/collaborations/{run_id}",
                              json={"status": "sparkles"}, headers=ADMIN)
        self.assertEqual(r.status_code, 400)
        r = self.client.patch(f"/api/v1/collaborations/{UNKNOWN_RUN}",
                              json={"status": "done"}, headers=ADMIN)
        self.assertEqual(r.status_code, 404)


if __name__ == "__main__":
    unittest.main()

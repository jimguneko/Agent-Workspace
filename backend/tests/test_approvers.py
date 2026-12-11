"""Approver delegation + approve/completed_at tests (v1.2, Group A items 2 + 6 + 7).

Covers the six new endpoints (GET/POST/DELETE /tickets/{id}/approvers
and /rooms/{id}/approvers) and the approve endpoint wiring:
- default-deny: 401 without a token on every new endpoint,
- 403 for a non-admin human token on grant/revoke,
- grant/list/revoke round-trip (idempotent grant, revoke of a missing
  row is 404),
- approve review -> done stamps completed_at; self-approval is 403
  (4-eyes, can_self_approve=False default).

Run:  PYTHONPATH=backend python -m unittest discover -s backend/tests -v
Requires: fastapi, sqlalchemy[asyncio], aiosqlite, argon2-cffi, httpx.

Note on the shared test DB: this module deliberately uses the same
/tmp/aw-test-wiring.db path as test_main_wiring (the app engine is
bound to DATABASE_URL at import; this module imports first
alphabetically). setUpClass deletes + recreates it, tearDownClass
removes it, so the other module's setUpClass starts clean too.
Tokens are set in setUpClass (the verifier reads env per call), so
import order between test modules cannot drop the member token.
Fixture UUIDs contain hex letters (a-f): SQLite gives UUID columns
NUMERIC affinity, so an all-digit hex UUID would be stored as an
integer and fail to read back — and a hex ending in "e<digits>"
would even parse as scientific notation (0e5 = 0). Avoid 'e' as the
first hex letter after the zeros too. A latent quirk of the dev
SQLite store, not of the endpoints.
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

from app.main import _async_session_factory, app  # noqa: E402
from app.models.core import Room, User  # noqa: E402
from app.models.office import Ticket  # noqa: E402

ADMIN_ID = uuid.UUID("00000000-0000-0000-0000-0000000000a1")
MEMBER_ID = uuid.UUID("00000000-0000-0000-0000-0000000000b2")
ROOM_ID = uuid.UUID("00000000-0000-0000-0000-0000000000c3")
TICKET_ID = uuid.UUID("00000000-0000-0000-0000-0000000000d4")
TICKET_SELF_ID = uuid.UUID("00000000-0000-0000-0000-0000000000f5")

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
            Ticket(id=TICKET_ID, room_id=ROOM_ID, title="Review me",
                   state="review", assignee_id=MEMBER_ID, created_by_id=ADMIN_ID),
            Ticket(id=TICKET_SELF_ID, room_id=ROOM_ID, title="Own work",
                   state="review", assignee_id=ADMIN_ID, created_by_id=ADMIN_ID),
        ):
            session.add(row)
            await session.commit()


async def _ticket_state(ticket_id):
    async with _async_session_factory() as session:
        ticket = await session.get(Ticket, ticket_id)
        return None if ticket is None else (ticket.state, ticket.completed_at)


class TestApprovers(unittest.TestCase):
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

    def test_new_endpoints_401_without_token(self):
        cases = [
            ("GET", f"/api/v1/tickets/{TICKET_ID}/approvers", None),
            ("POST", f"/api/v1/tickets/{TICKET_ID}/approvers", {"approver_id": str(MEMBER_ID)}),
            ("DELETE", f"/api/v1/tickets/{TICKET_ID}/approvers/{MEMBER_ID}", None),
            ("GET", f"/api/v1/rooms/{ROOM_ID}/approvers", None),
            ("POST", f"/api/v1/rooms/{ROOM_ID}/approvers", {"approver_id": str(MEMBER_ID)}),
            ("DELETE", f"/api/v1/rooms/{ROOM_ID}/approvers/{MEMBER_ID}", None),
        ]
        for method, path, body in cases:
            with self.subTest(path=path):
                r = self.client.request(method, path, json=body) if body is not None else self.client.request(method, path)
                self.assertEqual(r.status_code, 401, f"{method} {path} -> {r.status_code}")

    def test_member_403_on_grant_and_revoke(self):
        r = self.client.post(f"/api/v1/tickets/{TICKET_ID}/approvers",
                             json={"approver_id": str(MEMBER_ID)}, headers=MEMBER)
        self.assertEqual(r.status_code, 403)
        r = self.client.delete(f"/api/v1/tickets/{TICKET_ID}/approvers/{MEMBER_ID}",
                               headers=MEMBER)
        self.assertEqual(r.status_code, 403)
        r = self.client.post(f"/api/v1/rooms/{ROOM_ID}/approvers",
                             json={"approver_id": str(MEMBER_ID)}, headers=MEMBER)
        self.assertEqual(r.status_code, 403)

    def test_ticket_approver_round_trip(self):
        r = self.client.post(f"/api/v1/tickets/{TICKET_ID}/approvers",
                             json={"approver_id": str(MEMBER_ID)}, headers=ADMIN)
        self.assertEqual(r.status_code, 201, r.text)
        self.assertFalse(r.json()["existing"])
        r = self.client.post(f"/api/v1/tickets/{TICKET_ID}/approvers",
                             json={"approver_id": str(MEMBER_ID)}, headers=ADMIN)
        self.assertEqual(r.status_code, 201)
        self.assertTrue(r.json()["existing"])
        r = self.client.get(f"/api/v1/tickets/{TICKET_ID}/approvers", headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        self.assertEqual([a["approver_id"] for a in r.json()], [str(MEMBER_ID)])
        r = self.client.delete(f"/api/v1/tickets/{TICKET_ID}/approvers/{MEMBER_ID}",
                               headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        self.assertTrue(r.json()["revoked"])
        r = self.client.get(f"/api/v1/tickets/{TICKET_ID}/approvers", headers=ADMIN)
        self.assertEqual(r.json(), [])
        r = self.client.delete(f"/api/v1/tickets/{TICKET_ID}/approvers/{MEMBER_ID}",
                               headers=ADMIN)
        self.assertEqual(r.status_code, 404)

    def test_room_approver_round_trip(self):
        r = self.client.post(f"/api/v1/rooms/{ROOM_ID}/approvers",
                             json={"approver_id": str(MEMBER_ID), "scope": "ticket"},
                             headers=ADMIN)
        self.assertEqual(r.status_code, 201, r.text)
        r = self.client.get(f"/api/v1/rooms/{ROOM_ID}/approvers", headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        self.assertEqual(len(r.json()), 1)
        self.assertEqual(r.json()[0]["user_or_agent_id"], str(MEMBER_ID))
        self.assertEqual(r.json()[0]["scope"], "ticket")
        r = self.client.delete(f"/api/v1/rooms/{ROOM_ID}/approvers/{MEMBER_ID}",
                               headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        r = self.client.get(f"/api/v1/rooms/{ROOM_ID}/approvers", headers=ADMIN)
        self.assertEqual(r.json(), [])

    def test_approvers_404_for_unknown_ticket_or_room(self):
        unknown = "00000000-0000-0000-0000-0000000000f9"
        r = self.client.get(f"/api/v1/tickets/{unknown}/approvers", headers=ADMIN)
        self.assertEqual(r.status_code, 404)
        r = self.client.post(f"/api/v1/tickets/{unknown}/approvers",
                             json={"approver_id": str(MEMBER_ID)}, headers=ADMIN)
        self.assertEqual(r.status_code, 404)
        r = self.client.get(f"/api/v1/rooms/{unknown}/approvers", headers=ADMIN)
        self.assertEqual(r.status_code, 404)

    def test_approve_stamps_completed_at(self):
        r = self.client.post(f"/api/v1/tickets/{TICKET_ID}/approve", headers=ADMIN)
        self.assertEqual(r.status_code, 200, r.text)
        self.assertEqual(r.json()["state"], "done")
        self.assertIsNotNone(r.json().get("completed_at"))
        state, completed_at = asyncio.run(_ticket_state(TICKET_ID))
        self.assertEqual(state, "done")
        self.assertIsNotNone(completed_at)

    def test_self_approve_forbidden(self):
        r = self.client.post(f"/api/v1/tickets/{TICKET_SELF_ID}/approve", headers=ADMIN)
        self.assertEqual(r.status_code, 403)


if __name__ == "__main__":
    unittest.main()

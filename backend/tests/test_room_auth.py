"""Room PIN & Join Authentication tests (v1.4 — Argon2 + 5-failures/15m lockout)."""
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

from app.api.auth import hash_pin, verify_pin  # noqa: E402
from app.main import _async_session_factory, app  # noqa: E402
from app.models.core import Room, User  # noqa: E402

ADMIN_ID = uuid.UUID("00000000-0000-0000-0000-0000000000a1")
MEMBER_ID = uuid.UUID("00000000-0000-0000-0000-0000000000b2")
ROOM_JOIN_ID = uuid.UUID("00000000-0000-0000-0000-0000000000c4")
ROOM_LOCK_ID = uuid.UUID("00000000-0000-0000-0000-0000000000d5")
UNKNOWN_ROOM = uuid.UUID("00000000-0000-0000-0000-0000000000f9")

ADMIN = {"Authorization": "Bearer dev-admin-token"}
MEMBER = {"Authorization": "Bearer dev-member-token"}


async def _insert_fixtures():
    async with _async_session_factory() as session:
        for row in (
            User(id=ADMIN_ID, role="ADMIN"),
            User(id=MEMBER_ID, role="MEMBER"),
            Room(id=ROOM_JOIN_ID, name="team-alpha"),
            Room(id=ROOM_LOCK_ID, name="team-lockout"),
        ):
            session.add(row)
            await session.commit()


class TestPinHashing(unittest.TestCase):
    def test_argon2_pin_hash_and_verify(self):
        hashed = hash_pin("4829")
        self.assertTrue(hashed.startswith("$argon2"))
        self.assertNotIn("4829", hashed)
        self.assertTrue(verify_pin("4829", hashed))
        self.assertFalse(verify_pin("0000", hashed))
        self.assertFalse(verify_pin("abcd", hashed))
        with self.assertRaises(ValueError):
            hash_pin("123")


class TestRoomJoinAuthApi(unittest.TestCase):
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

    def test_set_pin_requires_admin(self):
        r_unauth = self.client.put(f"/api/v1/auth/rooms/{ROOM_JOIN_ID}/pin", json={"pin": "1234"})
        self.assertEqual(r_unauth.status_code, 401)
        r_member = self.client.put(
            f"/api/v1/auth/rooms/{ROOM_JOIN_ID}/pin", json={"pin": "1234"}, headers=MEMBER
        )
        self.assertEqual(r_member.status_code, 403)
        r_unknown = self.client.put(
            f"/api/v1/auth/rooms/{UNKNOWN_ROOM}/pin", json={"pin": "1234"}, headers=ADMIN
        )
        self.assertEqual(r_unknown.status_code, 404)

    def test_valid_pin_join_issues_working_bearer_token(self):
        r_set = self.client.put(
            f"/api/v1/auth/rooms/{ROOM_JOIN_ID}/pin", json={"pin": "7391"}, headers=ADMIN
        )
        self.assertEqual(r_set.status_code, 200)

        r_bad = self.client.post(
            "/api/v1/auth/room/join",
            json={"room_id": str(ROOM_JOIN_ID), "pin": "0000", "display_name": "Budi"},
        )
        self.assertEqual(r_bad.status_code, 401)

        r_ok = self.client.post(
            "/api/v1/auth/room/join",
            json={"room_id": str(ROOM_JOIN_ID), "pin": "7391", "display_name": "Budi"},
        )
        self.assertEqual(r_ok.status_code, 200, r_ok.text)
        data = r_ok.json()
        token = data["access_token"]
        self.assertTrue(token.startswith("rs_budi_"))
        self.assertEqual(data["role"], "MEMBER")

        # Verify the issued token authenticates against protected Office routes
        r_protected = self.client.get(
            "/api/v1/knowledge",
            headers={"Authorization": f"Bearer {token}"},
        )
        self.assertEqual(r_protected.status_code, 200)

    def test_five_failed_attempts_trigger_15min_lockout(self):
        r_set = self.client.put(
            f"/api/v1/auth/rooms/{ROOM_LOCK_ID}/pin", json={"pin": "2580"}, headers=ADMIN
        )
        self.assertEqual(r_set.status_code, 200)

        for i in range(5):
            r_fail = self.client.post(
                "/api/v1/auth/room/join",
                json={"room_id": str(ROOM_LOCK_ID), "pin": "9999", "display_name": f"Try{i}"},
            )
            self.assertEqual(r_fail.status_code, 401, f"attempt {i + 1} expected 401")

        # 6th attempt MUST return 429 Locked Out even when the CORRECT PIN is supplied!
        r_locked = self.client.post(
            "/api/v1/auth/room/join",
            json={"room_id": str(ROOM_LOCK_ID), "pin": "2580", "display_name": "BlockedEvenWithRightPin"},
        )
        self.assertEqual(r_locked.status_code, 429)


if __name__ == "__main__":
    unittest.main()

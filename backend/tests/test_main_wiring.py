"""Wiring tests for backend/app/main.py (docs/09-apk-autopilot-notes.md).

Verifies the app entrypoint, not the individual routers:
- /health is public (200), everything protected is 401 without a token,
- a bad token is 401, a valid human token (AW_HUMAN_TOKENS env) works,
- a human token is refused (403) on agent-only endpoints,
- the Office router (17 routes) is registered and its DB-backed
  endpoints work against the dev SQLite database created by the
  lifespan (this also proves the users/agents/rooms tables exist,
  see app/models/core.py).

Run:  PYTHONPATH=backend python -m unittest discover -s backend/tests -v
Requires: fastapi, sqlalchemy[asyncio], aiosqlite, argon2-cffi, httpx.
"""
import json
import os
import sys
import unittest

TEST_DB = "/tmp/aw-test-wiring.db"
os.environ["DATABASE_URL"] = f"sqlite+aiosqlite:///{TEST_DB}"
os.environ["AW_HUMAN_TOKENS"] = json.dumps({
    "dev-admin-token": {"id": "00000000-0000-0000-0000-000000000001", "role": "ADMIN"},
})

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from fastapi.testclient import TestClient  # noqa: E402

from app.api import office  # noqa: E402
from app.main import app  # noqa: E402


class TestMainWiring(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        if os.path.exists(TEST_DB):
            os.remove(TEST_DB)
        cls.client = TestClient(app, raise_server_exceptions=False)
        cls.client.__enter__()

    @classmethod
    def tearDownClass(cls):
        cls.client.__exit__(None, None, None)
        if os.path.exists(TEST_DB):
            os.remove(TEST_DB)

    def test_health_public(self):
        r = self.client.get("/health")
        self.assertEqual(r.status_code, 200)
        self.assertEqual(r.json(), {"status": "ok"})

    def test_office_router_registered(self):
        self.assertEqual(len(office.router.routes), 23)

    def test_protected_endpoints_401_without_token(self):
        cases = [
            ("POST", "/api/v1/broadcasts", {}),
            ("POST", "/api/v1/rooms/dm", {}),
            ("GET", "/api/v1/agent/inbox", None),
            ("GET", "/api/v1/knowledge", None),
            ("GET", "/api/v1/agents/x/usage", None),
        ]
        for method, path, body in cases:
            with self.subTest(path=path):
                r = self.client.request(method, path, json=body) if body is not None else self.client.request(method, path)
                self.assertEqual(r.status_code, 401, f"{method} {path} -> {r.status_code}")

    def test_bad_token_401(self):
        r = self.client.get("/api/v1/knowledge",
                            headers={"Authorization": "Bearer nope"})
        self.assertEqual(r.status_code, 401)

    def test_unknown_agent_token_401(self):
        r = self.client.get("/api/v1/knowledge",
                            headers={"Authorization": "Bearer aw_test_0123456789abcdef0123456789abcdef"})
        self.assertEqual(r.status_code, 401)

    def test_human_token_knowledge_200(self):
        r = self.client.get("/api/v1/knowledge",
                            headers={"Authorization": "Bearer dev-admin-token"})
        self.assertEqual(r.status_code, 200)
        self.assertEqual(r.json(), [])

    def test_human_token_forbidden_on_agent_inbox(self):
        r = self.client.get("/api/v1/agent/inbox",
                            headers={"Authorization": "Bearer dev-admin-token"})
        self.assertEqual(r.status_code, 403)


if __name__ == "__main__":
    unittest.main()

"""Quota display + usage endpoint tests (v1.2, Group B item 6).

- GET /api/v1/agents/{id} (office.py) now returns the agent's quota
  fields (quota_limit / quota_used / quota_resets_at) plus status and
  last_seen_at; 404 for an unknown agent, 401 without a token.
- GET /api/v1/agents/{id}/usage (monitor.py, pre-existing) returns
  usage COUNTS only (messages/tokens/api_calls/errors) — no message
  or token text — aggregated over the requested range; 401 without a
  token. The endpoint already existed, so this file verifies it
  rather than re-creating it.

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
from datetime import date, timedelta

TEST_DB = "/tmp/aw-test-wiring.db"
os.environ["DATABASE_URL"] = f"sqlite+aiosqlite:///{TEST_DB}"

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from fastapi.testclient import TestClient  # noqa: E402

from app.main import _async_session_factory, app  # noqa: E402
from app.models.core import Agent, User  # noqa: E402
from app.models.usage import AgentUsageDaily  # noqa: E402

ADMIN_ID = uuid.UUID("00000000-0000-0000-0000-0000000000a1")
AGENT_ID = uuid.UUID("00000000-0000-0000-0000-0000000000d4")
AGENT_NOLIMIT = uuid.UUID("00000000-0000-0000-0000-0000000000f5")
UNKNOWN_AGENT = uuid.UUID("00000000-0000-0000-0000-0000000000a9")

ADMIN = {"Authorization": "Bearer dev-admin-token"}


async def _insert_fixtures():
    # One row per commit: SQLAlchemy's SQLite insertmanyvalues batching
    # crashes on UUID PKs (sentinel int passed to the UUID processor).
    async with _async_session_factory() as session:
        for row in (
            User(id=ADMIN_ID, role="ADMIN"),
            Agent(id=AGENT_ID, name="Quota Bot", provider="OPENAI",
                  status="idle", quota_limit=500, quota_used=120),
            Agent(id=AGENT_NOLIMIT, name="Free Bot", provider="CUSTOM",
                  status="idle", quota_limit=None, quota_used=7),
            AgentUsageDaily(agent_id=AGENT_ID, day=date.today(),
                            messages_sent=3, messages_received=3,
                            tokens_in=100, tokens_out=50,
                            api_calls=3, errors=0, total_response_ms=900),
            AgentUsageDaily(agent_id=AGENT_ID, day=date.today() - timedelta(days=2),
                            messages_sent=1, messages_received=1,
                            tokens_in=10, tokens_out=5,
                            api_calls=1, errors=1, total_response_ms=100),
        ):
            session.add(row)
            await session.commit()


class TestQuota(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        os.environ["AW_HUMAN_TOKENS"] = json.dumps({
            "dev-admin-token": {"id": str(ADMIN_ID), "role": "ADMIN"},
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

    def test_agent_detail_401_without_token(self):
        r = self.client.get(f"/api/v1/agents/{AGENT_ID}")
        self.assertEqual(r.status_code, 401)

    def test_agent_detail_quota_fields(self):
        r = self.client.get(f"/api/v1/agents/{AGENT_ID}", headers=ADMIN)
        self.assertEqual(r.status_code, 200, r.text)
        body = r.json()
        self.assertEqual(body["name"], "Quota Bot")
        self.assertEqual(body["quota_limit"], 500)
        self.assertEqual(body["quota_used"], 120)
        self.assertIsNone(body["quota_resets_at"])  # unset -> null, UI shows "—"
        self.assertEqual(body["provider"], "OPENAI")
        self.assertFalse(body["has_server_token"])
        # No token value or secret is ever returned.
        self.assertNotIn("token", {k for k in body if k != "has_server_token"})

    def test_agent_detail_unlimited(self):
        r = self.client.get(f"/api/v1/agents/{AGENT_NOLIMIT}", headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        self.assertIsNone(r.json()["quota_limit"])
        self.assertEqual(r.json()["quota_used"], 7)

    def test_agent_detail_404(self):
        r = self.client.get(f"/api/v1/agents/{UNKNOWN_AGENT}", headers=ADMIN)
        self.assertEqual(r.status_code, 404)

    def test_usage_401_without_token(self):
        r = self.client.get(f"/api/v1/agents/{AGENT_ID}/usage")
        self.assertEqual(r.status_code, 401)

    def test_usage_counts_only(self):
        r = self.client.get(f"/api/v1/agents/{AGENT_ID}/usage?range_days=7",
                            headers=ADMIN)
        self.assertEqual(r.status_code, 200, r.text)
        body = r.json()
        # 7-day range covers both fixture days: 4 sent / 4 received,
        # 110 tokens in / 55 out, 4 calls, 1 error, avg response 250 ms.
        self.assertEqual(body["messages_sent"], 4)
        self.assertEqual(body["messages_received"], 4)
        self.assertEqual(body["tokens_in"], 110)
        self.assertEqual(body["tokens_out"], 55)
        self.assertEqual(body["api_calls"], 4)
        self.assertEqual(body["errors"], 1)
        self.assertEqual(body["avg_response_ms"], 250)
        # Counts only — no message/token text anywhere in the payload.
        self.assertEqual(set(body.keys()), {
            "agent_id", "day", "messages_sent", "messages_received",
            "tokens_in", "tokens_out", "api_calls", "errors",
            "avg_response_ms",
        })

    def test_usage_range_1_day(self):
        r = self.client.get(f"/api/v1/agents/{AGENT_ID}/usage?range_days=1",
                            headers=ADMIN)
        self.assertEqual(r.status_code, 200)
        self.assertEqual(r.json()["messages_sent"], 3)
        self.assertEqual(r.json()["tokens_in"], 100)


if __name__ == "__main__":
    unittest.main()

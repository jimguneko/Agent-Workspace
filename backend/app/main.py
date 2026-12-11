"""FastAPI entrypoint — Agent Workspace backend (Remote Mode).

Wiring completed (docs/09-apk-autopilot-notes.md):
- Office router registered via ``register_office_routers(app)``.
- Async session factory (``DATABASE_URL`` env; SQLite file by default
  for local dev, Postgres in production) wired into the Office router.
- Legacy sync routers (broadcasts / monitor / heartbeat) get a sync
  session via dependency overrides — their ``get_db`` placeholders
  are never called when the app runs through this entrypoint.
- Token verifier wired: ``aw_...`` agent tokens are checked against
  the ``agent_tokens`` table (Argon2 hash, revoked tokens rejected);
  human tokens come from the ``AW_HUMAN_TOKENS`` env var (JSON:
  ``{"<token>": {"id": "<uuid>", "role": "ADMIN"}}``). If neither
  matches, the caller gets 401 — default-deny, fail-closed.
- Event emitter: logs events for now. A WebSocket hub (``app/ws``)
  is the follow-up; events are never dropped silently, they are logged.
- FIFO queue worker: started once in the lifespan. Its ``run_job``
  is the fail-closed placeholder (returns ``"no_adapter"``) until
  the real per-agent adapter dispatch is plugged in — a queued job
  retries, then blocks its ticket, exactly like the backend
  ``_deliver_placeholder`` for broadcasts.

What is still NOT here (do not mistake this for a finished auth
service): token *issuance* — Room PIN login with Argon2 + lockout
(5 failures / 15 min) — lives in the auth service, not in this file.
``AW_HUMAN_TOKENS`` is an MVP/dev seam: set it in server env only,
never in the repo, and replace it with the real auth service before
production use. No token value is ever logged.
"""
from __future__ import annotations

import asyncio
import json
import logging
import os
from contextlib import asynccontextmanager
from datetime import datetime, timezone

from fastapi import FastAPI
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.orm import Session, sessionmaker

from app.api import broadcasts, collaboration, heartbeat, monitor, office, polls
from app.api.office import set_agent_token_verifier, set_event_emitter, set_session_factory
from app.core import security
from app.core.agent_tokens import verify_token
from app.models.base import Base
# Import every model module so Base.metadata holds all tables before
# create_all runs in the lifespan (core.py: users/agents/rooms).
from app.models import broadcast, collaboration as collaboration_models, core, office as office_models, polls as polls_models, usage  # noqa: F401
from app.models.office import AgentToken
from app.services import queue_worker

log = logging.getLogger("agent_workspace.main")

DATABASE_URL = os.environ.get(
    "DATABASE_URL", "sqlite+aiosqlite:///./agent_workspace.db"
)
HUMAN_TOKENS_ENV = "AW_HUMAN_TOKENS"


def _sync_database_url(async_url: str) -> str:
    """Map an async SQLAlchemy URL to its sync equivalent (legacy sync routers)."""
    if async_url.startswith("sqlite+aiosqlite://"):
        return "sqlite://" + async_url[len("sqlite+aiosqlite://"):]
    if async_url.startswith("postgresql+asyncpg://"):
        return "postgresql+psycopg2://" + async_url[len("postgresql+asyncpg://"):]
    return async_url


# --- Engines / session factories -------------------------------------------
_async_engine = create_async_engine(DATABASE_URL, future=True)
_async_session_factory = async_sessionmaker(_async_engine, expire_on_commit=False)
_sync_engine = None  # created lazily; sync routers only


def _sync_session_factory() -> Session:
    global _sync_engine
    if _sync_engine is None:
        from sqlalchemy import create_engine

        _sync_engine = create_engine(_sync_database_url(DATABASE_URL), future=True)
    return sessionmaker(bind=_sync_engine, future=True)()


def _sync_db():
    db = _sync_session_factory()
    try:
        yield db
    finally:
        db.close()


# --- Token verification -----------------------------------------------------
def _human_tokens() -> dict:
    raw = os.environ.get(HUMAN_TOKENS_ENV, "")
    if not raw:
        return {}
    try:
        parsed = json.loads(raw)
        return parsed if isinstance(parsed, dict) else {}
    except json.JSONDecodeError:
        log.warning("AW_HUMAN_TOKENS is not valid JSON; human tokens disabled")
        return {}


async def verify_bearer_token(token: str) -> dict | None:
    """Return a user dict, or None (401). Never logs the token value."""
    if token.startswith("aw_"):
        # Agent token: Argon2 hash check against the DB, revoked rejected.
        try:
            async with _async_session_factory() as session:
                rows = await session.execute(
                    select(AgentToken).where(AgentToken.revoked_at.is_(None))
                )
                for row in rows.scalars().all():
                    if verify_token(token, row.token_hash):
                        row.last_used_at = datetime.now(timezone.utc)
                        await session.commit()
                        return {"kind": "agent", "id": str(row.agent_id), "role": "agent"}
        except Exception:
            log.exception("agent token verification failed (fail-closed)")
            return None
        return None
    entry = _human_tokens().get(token)
    if isinstance(entry, dict) and entry.get("id") and entry.get("role"):
        return {"kind": "human", "id": str(entry["id"]), "role": str(entry["role"])}
    return None


async def _emit_event(event: str, payload: dict) -> None:
    # WebSocket hub follow-up (app/ws): log for now, never drop silently.
    log.info("event %s %s", event, {k: v for k, v in payload.items() if k != "token"})


async def _run_job_placeholder(ticket_id: str) -> str | None:
    """Fail-closed: no per-agent adapter dispatch plugged in yet."""
    return "no_adapter"


@asynccontextmanager
async def lifespan(app: FastAPI):
    # Dev convenience only: create tables for the local SQLite file.
    # Postgres deploys use the SQL migrations in database/ (Alembic).
    if DATABASE_URL.startswith("sqlite"):
        async with _async_engine.begin() as conn:
            await conn.run_sync(Base.metadata.create_all)
    worker_task = asyncio.create_task(
        queue_worker.run_worker(_async_session_factory, _run_job_placeholder, _emit_event)
    )
    try:
        yield
    finally:
        worker_task.cancel()
        try:
            await worker_task
        except asyncio.CancelledError:
            pass
        await _async_engine.dispose()


app = FastAPI(title="Agent Workspace", version="0.1.0", lifespan=lifespan)
app.include_router(broadcasts.router)
app.include_router(monitor.router)
app.include_router(heartbeat.router)
app.include_router(collaboration.router)
app.include_router(polls.router)
office.register_office_routers(app)

# Wire the Office router seams.
set_session_factory(_async_session_factory)
set_agent_token_verifier(verify_bearer_token)
set_event_emitter(_emit_event)
# Collaboration router seam (v1.2, Group B item 5): same session factory.
collaboration.set_session_factory(_async_session_factory)
# Polls router seam (v1.2, Group B item 11): same session factory.
polls.set_session_factory(_async_session_factory)
security.set_token_verifier(verify_bearer_token)

# Wire the legacy sync routers' get_db placeholders to the sync session.
app.dependency_overrides[broadcasts.get_db] = _sync_db
app.dependency_overrides[monitor.get_db] = _sync_db
app.dependency_overrides[heartbeat.get_db] = _sync_db


@app.get("/health")
async def health() -> dict:
    return {"status": "ok"}

"""FastAPI entrypoint — Agent Workspace backend (Remote Mode)."""
from __future__ import annotations

import asyncio
import json
import logging
import os
from contextlib import asynccontextmanager
from datetime import datetime, timezone

import httpx
from fastapi import FastAPI
from sqlalchemy import select
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine
from sqlalchemy.orm import Session, sessionmaker

from app.api import auth, broadcasts, collaboration, heartbeat, monitor, office, polls
from app.api.auth import verify_room_session_token
from app.api.office import set_agent_token_verifier, set_event_emitter, set_session_factory
from app.core import security
from app.core.agent_tokens import verify_token
from app.core.media_dispatch import MEDIA_PROVIDERS, dispatch_media_provider
from app.models.base import Base
# Import every model module so Base.metadata holds all tables before
# create_all runs in the lifespan (core.py: users/agents/rooms).
from app.models import auth as auth_models, broadcast, collaboration as collaboration_models, core, office as office_models, polls as polls_models, usage  # noqa: F401
from app.models.auth import RoomSession
from app.models.core import Agent
from app.models.office import AgentToken, Message, Ticket
from app.services import queue_worker
from app.ws import hub as ws_hub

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


_async_engine = create_async_engine(DATABASE_URL, future=True)
_async_session_factory = async_sessionmaker(_async_engine, expire_on_commit=False)
_sync_engine = None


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
    if token.startswith("rs_"):
        try:
            async with _async_session_factory() as session:
                rows = await session.execute(
                    select(RoomSession).where(RoomSession.revoked_at.is_(None))
                )
                for row in rows.scalars().all():
                    if verify_room_session_token(token, row.token_hash):
                        return {"kind": "human", "id": str(row.user_id), "role": str(row.role)}
        except Exception:
            log.exception("room session token verification failed (fail-closed)")
            return None
        return None
    entry = _human_tokens().get(token)
    if isinstance(entry, dict) and entry.get("id") and entry.get("role"):
        return {"kind": "human", "id": str(entry["id"]), "role": str(entry["role"])}
    return None


async def _emit_event(event: str, payload: dict) -> None:
    log.info("event %s %s", event, {k: v for k, v in payload.items() if k != "token"})
    await ws_hub.hub.emit(event, payload)


async def _dispatch_llm(provider: str, prompt: str) -> tuple[str | None, str | None]:
    """Server-side LLM & Media AI call using environment keys (Remote Mode). Returns (reply, error)."""
    prov = (provider or "OPENAI").upper()
    if prov in MEDIA_PROVIDERS:
        return await dispatch_media_provider(prov, prompt)
    try:
        async with httpx.AsyncClient(timeout=60.0) as client:
            if prov in ("OPENAI", "DEEPSEEK", "CUSTOM"):
                env_key = "DEEPSEEK_API_KEY" if prov == "DEEPSEEK" else "OPENAI_API_KEY"
                api_key = os.environ.get(env_key, "").strip()
                if not api_key:
                    return None, "no_adapter"
                base_url = (
                    "https://api.deepseek.com/v1"
                    if prov == "DEEPSEEK"
                    else os.environ.get("OPENAI_BASE_URL", "https://api.openai.com/v1").rstrip("/")
                )
                model = "deepseek-chat" if prov == "DEEPSEEK" else "gpt-4o-mini"
                resp = await client.post(
                    f"{base_url}/chat/completions",
                    headers={"Authorization": f"Bearer {api_key}"},
                    json={"model": model, "messages": [{"role": "user", "content": prompt}], "max_tokens": 1024},
                )
                if resp.status_code >= 300:
                    return None, f"http_{resp.status_code}"
                content = resp.json().get("choices", [{}])[0].get("message", {}).get("content", "")
                return content.strip() or "(Empty response)", None

            if prov == "ANTHROPIC":
                api_key = os.environ.get("ANTHROPIC_API_KEY", "").strip()
                if not api_key:
                    return None, "no_adapter"
                resp = await client.post(
                    "https://api.anthropic.com/v1/messages",
                    headers={"x-api-key": api_key, "anthropic-version": "2023-06-01"},
                    json={"model": "claude-3-5-haiku-latest", "max_tokens": 1024, "messages": [{"role": "user", "content": prompt}]},
                )
                if resp.status_code >= 300:
                    return None, f"http_{resp.status_code}"
                blocks = resp.json().get("content", [])
                text = "\n".join(b.get("text", "") for b in blocks if b.get("type") == "text").strip()
                return text or "(Empty response)", None

            if prov == "GEMINI":
                api_key = os.environ.get("GEMINI_API_KEY", "").strip()
                if not api_key:
                    return None, "no_adapter"
                resp = await client.post(
                    "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent",
                    headers={"x-goog-api-key": api_key},
                    json={"contents": [{"role": "user", "parts": [{"text": prompt}]}]},
                )
                if resp.status_code >= 300:
                    return None, f"http_{resp.status_code}"
                parts = resp.json().get("candidates", [{}])[0].get("content", {}).get("parts", [])
                text = "\n".join(p.get("text", "") for p in parts).strip()
                return text or "(Empty response)", None
    except httpx.TimeoutException:
        return None, "timeout"
    except Exception:
        return None, "adapter_error"
    return None, "no_adapter"


async def _run_job(ticket_id: str) -> str | None:
    """Execute a queued ticket via its assigned agent's provider env key (fail-closed)."""
    try:
        async with _async_session_factory() as session:
            ticket = await session.get(Ticket, ticket_id)
            if ticket is None:
                return "ticket_not_found"
            provider = "OPENAI"
            agent_name = "Agent"
            if ticket.assignee_id:
                agent = await session.get(Agent, ticket.assignee_id)
                if agent is not None:
                    provider = agent.provider
                    agent_name = agent.name
            prompt = f"Task: {ticket.title}\nDetails: {ticket.description}"
            reply, err = await _dispatch_llm(provider, prompt)
            if err is not None:
                return err
            if ticket.assignee_id:
                session.add(
                    Message(
                        room_id=ticket.room_id,
                        sender_id=ticket.assignee_id,
                        sender_name=agent_name,
                        sender_type="agent",
                        body=f"[{ticket.title}]\n{reply}",
                    )
                )
                await session.commit()
            return None
    except Exception:
        return "no_adapter"


@asynccontextmanager
async def lifespan(app: FastAPI):
    auto_create = DATABASE_URL.startswith("sqlite") or os.environ.get("AW_AUTO_CREATE_TABLES", "0") == "1"
    if auto_create:
        async with _async_engine.begin() as conn:
            await conn.run_sync(Base.metadata.create_all)
    worker_task = asyncio.create_task(
        queue_worker.run_worker(_async_session_factory, _run_job, _emit_event)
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


app = FastAPI(title="Agent Workspace", version="1.4.0", lifespan=lifespan)
app.include_router(auth.router)
app.include_router(broadcasts.router)
app.include_router(monitor.router)
app.include_router(heartbeat.router)
app.include_router(collaboration.router)
app.include_router(polls.router)
app.include_router(ws_hub.router)
office.register_office_routers(app)

set_session_factory(_async_session_factory)
set_agent_token_verifier(verify_bearer_token)
set_event_emitter(_emit_event)
auth.set_session_factory(_async_session_factory)
collaboration.set_session_factory(_async_session_factory)
polls.set_session_factory(_async_session_factory)
security.set_token_verifier(verify_bearer_token)
ws_hub.set_ws_token_verifier(verify_bearer_token)

app.dependency_overrides[broadcasts.get_db] = _sync_db
app.dependency_overrides[monitor.get_db] = _sync_db
app.dependency_overrides[heartbeat.get_db] = _sync_db


@app.get("/health")
async def health() -> dict:
    return {"status": "ok"}

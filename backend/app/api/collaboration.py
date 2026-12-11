"""Collaboration runs API (v1.2, Group B item 5).

Default-deny: every endpoint requires authentication via
``get_current_user``. These endpoints PERSIST runs + steps recorded by
the Solo client (Android ``CollaborationUseCase``) — the backend does
not execute steps itself, because it has no per-agent adapter dispatch
yet (same as the queue ``run_job`` placeholder in ``app/main.py``).
A recorded step output is therefore always a real adapter reply from
the client; this API never invents one.

Endpoints:
  POST /api/v1/rooms/{room_id}/collaborations   create a run
  GET  /api/v1/rooms/{room_id}/collaborations   list runs (newest first)
  GET  /api/v1/collaborations/{run_id}          run + its steps
  POST /api/v1/collaborations/{run_id}/steps    record a step
  PATCH /api/v1/collaborations/{run_id}         update status / summary
"""
from __future__ import annotations

import uuid

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, Field
from sqlalchemy import select

from app.core.collaboration_rules import (
    DEFAULT_ROUNDS, RUN_STATUSES, validate_run, validate_step,
)
from app.core.security import get_current_user
from app.models.collaboration import CollaborationRun, CollaborationStep
from app.models.core import Room

router = APIRouter(prefix="/api/v1")

_session_factory = None  # wired by the app: callable() -> AsyncSession


def set_session_factory(factory) -> None:
    global _session_factory
    _session_factory = factory


def _require_session():
    if _session_factory is None:
        raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                            detail="Database not wired")
    return _session_factory()


# ---------------------------------------------------------------------------
# Schemas
# ---------------------------------------------------------------------------

class CreateRunRequest(BaseModel):
    mode: str
    task: str
    rounds: int = DEFAULT_ROUNDS
    max_revisions: int = 2
    commander_id: uuid.UUID | None = None
    agent_ids: list[uuid.UUID] = []
    author_id: uuid.UUID | None = None
    reviewer_id: uuid.UUID | None = None
    ticket_id: uuid.UUID | None = None


class RecordStepRequest(BaseModel):
    agent_id: uuid.UUID
    agent_name: str = Field(default="", max_length=200)
    label: str = Field(default="", max_length=200)
    status: str = "done"
    output: str | None = None
    error: str | None = Field(default=None, max_length=120)


class UpdateRunRequest(BaseModel):
    status: str | None = None
    summary: str | None = None


# ---------------------------------------------------------------------------
# Serializers
# ---------------------------------------------------------------------------

def _step_out(step: CollaborationStep) -> dict:
    return {
        "id": str(step.id), "run_id": str(step.run_id),
        "agent_id": str(step.agent_id), "agent_name": step.agent_name,
        "label": step.label, "status": step.status,
        "output": step.output, "error": step.error,
        "created_at": step.created_at.isoformat() if step.created_at else None,
        "updated_at": step.updated_at.isoformat() if step.updated_at else None,
    }


def _run_out(run: CollaborationRun, steps=None) -> dict:
    out = {
        "id": str(run.id), "room_id": str(run.room_id), "mode": run.mode,
        "commander_id": str(run.commander_id) if run.commander_id else None,
        "task": run.task, "rounds": run.rounds, "max_revisions": run.max_revisions,
        "status": run.status, "summary": run.summary,
        "ticket_id": str(run.ticket_id) if run.ticket_id else None,
        "created_at": run.created_at.isoformat() if run.created_at else None,
        "updated_at": run.updated_at.isoformat() if run.updated_at else None,
    }
    if steps is not None:
        out["steps"] = [_step_out(s) for s in steps]
    return out


async def _get_room_or_404(session, room_id: uuid.UUID) -> Room:
    result = await session.execute(select(Room).where(Room.id == room_id))
    room = result.scalars().first()
    if room is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Room not found")
    return room


async def _get_run_or_404(session, run_id: uuid.UUID) -> CollaborationRun:
    result = await session.execute(
        select(CollaborationRun).where(CollaborationRun.id == run_id))
    run = result.scalars().first()
    if run is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND,
                            detail="Collaboration run not found")
    return run


# ---------------------------------------------------------------------------
# Endpoints
# ---------------------------------------------------------------------------

@router.post("/rooms/{room_id}/collaborations", status_code=status.HTTP_201_CREATED)
async def create_run(room_id: uuid.UUID, body: CreateRunRequest,
                     user: dict = Depends(get_current_user)):
    ok, reason = validate_run(
        body.mode, body.task, body.rounds,
        commander_id=body.commander_id, agent_ids=body.agent_ids,
        author_id=body.author_id, reviewer_id=body.reviewer_id)
    if not ok:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=reason)
    session = _require_session()
    async with session:
        await _get_room_or_404(session, room_id)
        run = CollaborationRun(
            room_id=room_id, mode=body.mode, task=body.task.strip(),
            rounds=body.rounds, max_revisions=body.max_revisions,
            commander_id=body.commander_id or body.author_id,
            ticket_id=body.ticket_id, status="running",
        )
        session.add(run)
        await session.commit()
        return _run_out(run)


@router.get("/rooms/{room_id}/collaborations")
async def list_runs(room_id: uuid.UUID, user: dict = Depends(get_current_user)):
    session = _require_session()
    async with session:
        await _get_room_or_404(session, room_id)
        result = await session.execute(
            select(CollaborationRun)
            .where(CollaborationRun.room_id == room_id)
            .order_by(CollaborationRun.created_at.desc()))
        return [_run_out(r) for r in result.scalars().all()]


@router.get("/collaborations/{run_id}")
async def get_run(run_id: uuid.UUID, user: dict = Depends(get_current_user)):
    session = _require_session()
    async with session:
        run = await _get_run_or_404(session, run_id)
        result = await session.execute(
            select(CollaborationStep)
            .where(CollaborationStep.run_id == run_id)
            .order_by(CollaborationStep.created_at.asc()))
        return _run_out(run, steps=result.scalars().all())


@router.post("/collaborations/{run_id}/steps", status_code=status.HTTP_201_CREATED)
async def record_step(run_id: uuid.UUID, body: RecordStepRequest,
                      user: dict = Depends(get_current_user)):
    ok, reason = validate_step(body.status, body.output, body.error)
    if not ok:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=reason)
    session = _require_session()
    async with session:
        run = await _get_run_or_404(session, run_id)
        step = CollaborationStep(
            run_id=run.id, agent_id=body.agent_id, agent_name=body.agent_name,
            label=body.label, status=body.status,
            output=body.output, error=body.error,
        )
        session.add(step)
        await session.commit()
        return _step_out(step)


@router.patch("/collaborations/{run_id}")
async def update_run(run_id: uuid.UUID, body: UpdateRunRequest,
                     user: dict = Depends(get_current_user)):
    if body.status is not None and body.status not in RUN_STATUSES:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST,
                            detail=f"Unknown run status: {body.status}")
    session = _require_session()
    async with session:
        run = await _get_run_or_404(session, run_id)
        if body.status is not None:
            run.status = body.status
        if body.summary is not None:
            run.summary = body.summary
        await session.commit()
        # updated_at is a server-side onupdate column: it is expired
        # after commit, and reading it lazily would raise MissingGreenlet
        # in async context — refresh explicitly before serializing.
        await session.refresh(run)
        return _run_out(run)


def register_collaboration_router(app) -> None:
    """Call from the app lifespan (same pattern as office.register_office_routers)."""
    app.include_router(router)

"""FIFO queue worker (docs/04 §2.4). Asyncio in-process worker, no
Celery/Redis in MVP — the queue persists in Postgres, not in memory.

Flow: startup recovery (re-queue stale RUNNING once) -> take the oldest
due QUEUED job (ORDER BY created_at ASC) -> mark RUNNING -> run the
ticket's adapter job via the injected ``run_job`` callable ->
success: DONE (ticket moves to DONE via the normal transition, by the
caller) -> failure: retry with back-off 1m/5m/15m, max 3 attempts ->
exhausted: ticket -> BLOCKED + audit entry + WebSocket ``ticket.blocked``.
A job never silently disappears.
"""
from __future__ import annotations

import asyncio
import logging
from datetime import datetime, timedelta, timezone

from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.ticket_rules import can_transition, next_retry_at, should_retry
from app.models.office import JobQueue, Ticket

log = logging.getLogger("agent_workspace.queue_worker")

STALE_RUNNING_AFTER = timedelta(minutes=5)


async def startup_recovery(session: AsyncSession) -> int:
    """Re-queue RUNNING jobs older than the heartbeat timeout, once."""
    stale_before = datetime.now(timezone.utc) - STALE_RUNNING_AFTER
    result = await session.execute(
        update(JobQueue)
        .where(JobQueue.status == "running", JobQueue.updated_at < stale_before)
        .values(status="queued")
    )
    await session.commit()
    return result.rowcount or 0


async def next_due_job(session: AsyncSession) -> JobQueue | None:
    now = datetime.now(timezone.utc)
    result = await session.execute(
        select(JobQueue)
        .where(JobQueue.status == "queued")
        .where((JobQueue.next_retry_at.is_(None)) | (JobQueue.next_retry_at <= now))
        .order_by(JobQueue.created_at.asc())
        .limit(1)
    )
    return result.scalars().first()


async def process_one(session: AsyncSession, run_job, emit_event) -> str:
    """Process a single due job. Returns 'idle' | 'done' | 'retry' | 'exhausted'."""
    job = await next_due_job(session)
    if job is None:
        return "idle"
    job.status = "running"
    await session.commit()

    error = await run_job(str(job.ticket_id))
    now = datetime.now(timezone.utc)
    if error is None:
        job.status = "done"
        job.updated_at = now
        await session.commit()
        return "done"

    job.attempts += 1
    job.last_error = str(error)[:120]
    job.updated_at = now
    if should_retry(job.attempts):
        job.status = "queued"
        job.next_retry_at = next_retry_at(job.attempts, now)
        await session.commit()
        return "retry"

    job.status = "failed"
    await session.commit()
    # Exhausted -> ticket BLOCKED + audit + WS ticket.blocked.
    ticket = await session.get(Ticket, job.ticket_id)
    if ticket is not None and can_transition(ticket.state, "blocked"):
        ticket.state = "blocked"
        ticket.is_queued = False
        ticket.updated_at = now
        await session.commit()
        await emit_event("ticket.blocked", {
            "ticket_id": str(ticket.id), "room_id": str(ticket.room_id),
            "reason": "queue_retries_exhausted", "last_error": job.last_error,
        })
        log.warning("ticket %s blocked after %d queue attempts", ticket.id, job.attempts)
    return "exhausted"


async def run_worker(session_factory, run_job, emit_event, *, poll_seconds: float = 5.0):
    """Long-running loop. One worker task; started once by the app lifespan."""
    async with session_factory() as session:
        recovered = await startup_recovery(session)
        if recovered:
            log.info("queue startup recovery: re-queued %d stale jobs", recovered)
    while True:
        try:
            async with session_factory() as session:
                outcome = await process_one(session, run_job, emit_event)
            await asyncio.sleep(poll_seconds if outcome == "idle" else 0.1)
        except asyncio.CancelledError:
            raise
        except Exception:  # worker must not die on one bad job
            log.exception("queue worker iteration failed")
            await asyncio.sleep(poll_seconds)

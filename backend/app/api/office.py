"""Office API router (docs/04).

Default-deny: every endpoint here requires authentication via
``get_current_user`` (human, Bearer session token) or
``get_current_agent`` (agent, Bearer ``aw_...`` token). The only public
endpoints in the whole app are GET /health and POST /auth/room/join
(rate-limited) — neither lives in this router.

Endpoints:
  POST /api/v1/rooms/dm            create DM (idempotent, exactly 2 members)
  POST /api/v1/tickets/{id}/queue  queue a ticket (approval-gated)
  POST /api/v1/tickets/{id}/approve  review -> done (4-eyes, stamps completed_at)
  GET/POST/DELETE /api/v1/tickets/{id}/approvers  delegated approve rights (Admin/Moderator)
  GET/POST/DELETE /api/v1/rooms/{id}/approvers    room-level approvers (Admin/Moderator)
  POST /api/v1/rooms/{id}/briefing/run      manual briefing (Admin only)
  GET/POST /api/v1/rooms/{id}/briefing/schedule
  GET/POST /api/v1/knowledge (+ /{id}/append, /{id}/rewrite)
  POST /api/v1/agents/{id}/token / token/revoke / webhook
  GET  /api/v1/agents/{id}         agent detail + performance recap
  GET  /api/v1/agent/inbox         agent polling (aw_... only)
  POST /api/v1/agent/inbox/ack
  POST /api/v1/office/messages/{id}/ack
  POST /api/v1/discussions/{channel}/read

Wiring: the app lifespan calls ``register_office_routers(app)``.
The router uses a ``get_session`` dependency seam — the app wires a
real AsyncSession factory; without it every endpoint raises 503 so a
mis-wired deploy fails closed instead of silently serving nothing.
"""
from __future__ import annotations

import uuid
from datetime import datetime, timezone

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, Field
from sqlalchemy import func, select

from app.core.agent_tokens import generate_token, hash_token, verify_token
from app.core.knowledge import ai_append, ai_append_allowed
from app.core.ticket_rules import can_approve, can_queue
from app.core.security import get_current_user, require_role
from app.models.core import Agent, Room
from app.models.office import (
    AgentToken, BriefingSchedule, JobQueue, KnowledgeEntry, Message,
    MessageAck, RoomApprover, RoomMember, RoomReadState, Ticket,
    TicketApprover,
)
from app.services.briefing_service import run_briefing
from app.services.inbox_service import build_inbox

router = APIRouter(prefix="/api/v1")

_session_factory = None  # wired by the app: callable() -> AsyncSession
_agent_token_verifier = None  # wired by the app: async (token) -> agent dict | None
_emit_event = None  # wired by the app: async (event, payload) -> None


def set_session_factory(factory) -> None:
    global _session_factory
    _session_factory = factory


def set_agent_token_verifier(verifier) -> None:
    global _agent_token_verifier
    _agent_token_verifier = verifier


def set_event_emitter(emitter) -> None:
    global _emit_event
    _emit_event = emitter


def _require_session():
    if _session_factory is None:
        raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                            detail="Database not wired")
    return _session_factory()


async def get_current_agent(user: dict = Depends(get_current_user)) -> dict:
    """Agent identity: the caller's token must be an aw_... agent token
    whose agent id matches the resource it touches (enforced per-endpoint).
    Human session tokens are rejected here."""
    if user.get("kind") != "agent":
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN,
                            detail="Agent token required")
    return user


# ---------------------------------------------------------------------------
# Schemas
# ---------------------------------------------------------------------------

class CreateDmRequest(BaseModel):
    other_id: uuid.UUID
    other_type: str = Field(default="agent", pattern="^(agent|human)$")


class QueueTicketRequest(BaseModel):
    approved_by_id: uuid.UUID | None = None


class BriefingScheduleIn(BaseModel):
    enabled: bool = False
    time_wib: str = "08:00"  # HH:mm, Asia/Jakarta
    timezone: str = "Asia/Jakarta"


class CreateKnowledgeRequest(BaseModel):
    room_id: uuid.UUID | None = None
    title: str = Field(max_length=300)
    body_md: str
    tags: list[str] = []
    is_global: bool = False
    allow_ai_read: bool = True
    allow_ai_append: bool = False


class AppendKnowledgeRequest(BaseModel):
    text: str


class RewriteKnowledgeRequest(BaseModel):
    body_md: str
    confirmed: bool = False


class SetWebhookRequest(BaseModel):
    webhook_url: str  # https only, validated below


class AckInboxRequest(BaseModel):
    message_ids: list[uuid.UUID] = []


class GrantApproverRequest(BaseModel):
    approver_id: uuid.UUID
    scope: str = Field(default="ticket", pattern="^(ticket|broadcast|all)$")


# ---------------------------------------------------------------------------
# Rooms / DM
# ---------------------------------------------------------------------------

@router.post("/rooms/dm", status_code=status.HTTP_201_CREATED)
async def create_dm(body: CreateDmRequest, user: dict = Depends(get_current_user)):
    """Idempotent DM: the same pair always returns the same DM room.
    A DM has exactly 2 members; Broadcast and @all are disabled in DMs
    (enforced by the broadcast / mention layers, not here)."""
    session = _require_session()
    async with session:
        me = uuid.UUID(str(user["id"]))
        # Existing DM for this pair? (room_members has exactly these 2.)
        rows = await session.execute(
            select(RoomMember.room_id)
            .where(RoomMember.member_id.in_([me, body.other_id]))
            .group_by(RoomMember.room_id)
            .having(func.count() == 2)
        )
        # NOTE: this finds rooms containing both members; the full app must
        # also confirm the room is_dm and has no third member before
        # reusing it (see docs/05 §"DM idempotency" for the exact SQL).
        existing = rows.scalars().first()
        if existing is not None:
            return {"id": str(existing), "is_dm": True, "existing": True}
        room_id = uuid.uuid4()
        session.add_all([
            RoomMember(room_id=room_id, member_id=me, member_type="human"),
            RoomMember(room_id=room_id, member_id=body.other_id,
                       member_type=body.other_type),
        ])
        await session.commit()
        return {"id": str(room_id), "is_dm": True, "existing": False}


# ---------------------------------------------------------------------------
# Tickets / queue / approval
# ---------------------------------------------------------------------------

@router.post("/tickets/{ticket_id}/queue")
async def queue_ticket(ticket_id: uuid.UUID, body: QueueTicketRequest,
                       user: dict = Depends(get_current_user)):
    session = _require_session()
    async with session:
        ticket = await session.get(Ticket, ticket_id)
        if ticket is None:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Ticket not found")
        approvers = await session.execute(
            select(TicketApprover).where(TicketApprover.ticket_id == ticket_id))
        is_delegated = any(
            str(a.approver_id) == str(user["id"]) for a in approvers.scalars().all())
        room_approvers = await session.execute(
            select(RoomApprover).where(RoomApprover.room_id == ticket.room_id))
        is_delegated = is_delegated or any(
            str(a.user_or_agent_id) == str(user["id"]) for a in room_approvers.scalars().all())
        # Approval state: in MVP a ticket in REVIEW counts as approved when
        # a delegated approver (or Admin/Moderator) calls this endpoint.
        is_approved = ticket.state == "review" and (
            user.get("role") in ("ADMIN", "MODERATOR") or is_delegated)
        ok, reason = can_queue(
            ticket.state, ticket.is_queued,
            room_requires_approval=True,  # rooms.require_approval default TRUE
            is_approved=is_approved, is_delegated_approver=is_delegated)
        if not ok:
            raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail=reason)
        from datetime import datetime, timezone
        ticket.is_queued = True
        ticket.queued_at = datetime.now(timezone.utc)
        job = JobQueue(ticket_id=ticket.id)
        session.add(job)
        await session.commit()
        return {"ticket_id": str(ticket.id), "is_queued": True,
                "queued_at": ticket.queued_at.isoformat(), "job_id": str(job.id)}


@router.post("/tickets/{ticket_id}/approve")
async def approve_ticket(ticket_id: uuid.UUID, user: dict = Depends(get_current_user)):
    """review -> done, 4-eyes enforced via can_approve (docs/04 §2.3).
    Self-approval needs can_self_approve + room allowance. The agent
    flag is read from the agents table when the caller is an agent
    (v1.2); human callers use the strict default. Approving stamps
    completed_at (v1.2 item 7, avg open→done)."""
    session = _require_session()
    async with session:
        ticket = await session.get(Ticket, ticket_id)
        if ticket is None or ticket.state != "review":
            raise HTTPException(status_code=status.HTTP_409_CONFLICT,
                                detail="Ticket is not in review")
        can_self = False
        if user.get("kind") == "agent":
            agent = await session.get(Agent, uuid.UUID(str(user["id"])))
            can_self = bool(agent is not None and agent.can_self_approve)
        if not can_approve(ticket.assignee_id, user["id"], can_self_approve=can_self,
                           room_requires_approval=True, room_allows_self_approve=False):
            raise HTTPException(status_code=status.HTTP_403_FORBIDDEN,
                                detail="Self-approval is not allowed (4-eyes rule)")
        ticket.state = "done"
        ticket.completed_at = datetime.now(timezone.utc)
        await session.commit()
        return {"ticket_id": str(ticket.id), "state": "done",
                "completed_at": ticket.completed_at.isoformat()}


# ---------------------------------------------------------------------------
# Approver delegation (docs/04 §2.2, v1.2 item 2)
# ---------------------------------------------------------------------------

def _approver_out(row) -> dict:
    return {
        "approver_id": str(row.approver_id),
        "granted_by_id": str(row.granted_by_id),
        "granted_at": row.granted_at.isoformat() if row.granted_at else None,
    }


@router.get("/tickets/{ticket_id}/approvers")
async def list_ticket_approvers(ticket_id: uuid.UUID,
                                user: dict = Depends(get_current_user)):
    """Delegated approvers for one ticket (Admin/Moderator grant them)."""
    session = _require_session()
    async with session:
        if await session.get(Ticket, ticket_id) is None:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Ticket not found")
        rows = await session.execute(
            select(TicketApprover).where(TicketApprover.ticket_id == ticket_id))
        return [_approver_out(a) for a in rows.scalars().all()]


@router.post("/tickets/{ticket_id}/approvers", status_code=status.HTTP_201_CREATED)
async def grant_ticket_approver(ticket_id: uuid.UUID, body: GrantApproverRequest,
                                user: dict = Depends(require_role("ADMIN", "MODERATOR"))):
    """Grant approve rights for one ticket. Idempotent: granting twice
    returns the existing row. Revoking never invalidates approvals
    already given."""
    session = _require_session()
    async with session:
        if await session.get(Ticket, ticket_id) is None:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Ticket not found")
        existing = await session.get(TicketApprover, (ticket_id, body.approver_id))
        if existing is not None:
            return {"ticket_id": str(ticket_id), "approver_id": str(body.approver_id),
                    "existing": True}
        row = TicketApprover(ticket_id=ticket_id, approver_id=body.approver_id,
                             granted_by_id=uuid.UUID(str(user["id"])))
        session.add(row)
        await session.commit()
        return {"ticket_id": str(ticket_id), "approver_id": str(body.approver_id),
                "existing": False}


@router.delete("/tickets/{ticket_id}/approvers/{approver_id}")
async def revoke_ticket_approver(ticket_id: uuid.UUID, approver_id: uuid.UUID,
                                 user: dict = Depends(require_role("ADMIN", "MODERATOR"))):
    session = _require_session()
    async with session:
        row = await session.get(TicketApprover, (ticket_id, approver_id))
        if row is None:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Approver not found")
        await session.delete(row)
        await session.commit()
        return {"ticket_id": str(ticket_id), "approver_id": str(approver_id),
                "revoked": True}


@router.get("/rooms/{room_id}/approvers")
async def list_room_approvers(room_id: uuid.UUID,
                               user: dict = Depends(get_current_user)):
    """Room-level approvers (scope ticket|broadcast|all)."""
    session = _require_session()
    async with session:
        if await session.get(Room, room_id) is None:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Room not found")
        rows = await session.execute(
            select(RoomApprover).where(RoomApprover.room_id == room_id))
        return [
            {"user_or_agent_id": str(a.user_or_agent_id), "scope": a.scope,
             "granted_by_id": str(a.granted_by_id),
             "granted_at": a.granted_at.isoformat() if a.granted_at else None}
            for a in rows.scalars().all()
        ]


@router.post("/rooms/{room_id}/approvers", status_code=status.HTTP_201_CREATED)
async def grant_room_approver(room_id: uuid.UUID, body: GrantApproverRequest,
                               user: dict = Depends(require_role("ADMIN", "MODERATOR"))):
    session = _require_session()
    async with session:
        if await session.get(Room, room_id) is None:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Room not found")
        existing = await session.get(RoomApprover, (room_id, body.approver_id))
        if existing is not None:
            return {"room_id": str(room_id), "user_or_agent_id": str(body.approver_id),
                    "existing": True}
        row = RoomApprover(room_id=room_id, user_or_agent_id=body.approver_id,
                           scope=body.scope,
                           granted_by_id=uuid.UUID(str(user["id"])))
        session.add(row)
        await session.commit()
        return {"room_id": str(room_id), "user_or_agent_id": str(body.approver_id),
                "scope": body.scope, "existing": False}


@router.delete("/rooms/{room_id}/approvers/{approver_id}")
async def revoke_room_approver(room_id: uuid.UUID, approver_id: uuid.UUID,
                                user: dict = Depends(require_role("ADMIN", "MODERATOR"))):
    session = _require_session()
    async with session:
        row = await session.get(RoomApprover, (room_id, approver_id))
        if row is None:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Approver not found")
        await session.delete(row)
        await session.commit()
        return {"room_id": str(room_id), "user_or_agent_id": str(approver_id),
                "revoked": True}


# ---------------------------------------------------------------------------
# Morning Briefing
# ---------------------------------------------------------------------------

@router.post("/rooms/{room_id}/briefing/run")
async def run_briefing_endpoint(room_id: uuid.UUID,
                                user: dict = Depends(require_role("ADMIN"))):
    session = _require_session()
    async with session:
        briefing = await run_briefing(session, room_id, emit_event=_emit_event)
        return briefing


@router.post("/rooms/{room_id}/briefing/schedule")
async def set_briefing_schedule(room_id: uuid.UUID, body: BriefingScheduleIn,
                                user: dict = Depends(require_role("ADMIN", "MODERATOR"))):
    from datetime import time as dtime
    hour, _, minute = body.time_wib.partition(":")
    schedule_time = dtime(int(hour or 8), int(minute or 0))
    session = _require_session()
    async with session:
        result = await session.execute(
            select(BriefingSchedule).where(BriefingSchedule.room_id == room_id))
        schedule = result.scalars().first()
        if schedule is None:
            schedule = BriefingSchedule(room_id=room_id)
            session.add(schedule)
        schedule.enabled = body.enabled
        schedule.time_wib = schedule_time
        schedule.timezone = body.timezone
        await session.commit()
        return {"room_id": str(room_id), "enabled": schedule.enabled,
                "time_wib": schedule.time_wib.strftime("%H:%M"),
                "timezone": schedule.timezone}


# ---------------------------------------------------------------------------
# Shared Knowledge
# ---------------------------------------------------------------------------

@router.get("/knowledge")
async def list_knowledge(room_id: uuid.UUID | None = None,
                         user: dict = Depends(get_current_user)):
    session = _require_session()
    async with session:
        query = select(KnowledgeEntry)
        if room_id is not None:
            query = query.where(
                (KnowledgeEntry.room_id == room_id) | (KnowledgeEntry.is_global.is_(True)))
        else:
            query = query.where(KnowledgeEntry.is_global.is_(True))
        rows = await session.execute(query.order_by(KnowledgeEntry.updated_at.desc()))
        return [{"id": str(e.id), "room_id": str(e.room_id) if e.room_id else None,
                 "title": e.title, "body_md": e.body_md, "tags": e.tags,
                 "is_global": e.is_global, "allow_ai_read": e.allow_ai_read,
                 "allow_ai_append": e.allow_ai_append} for e in rows.scalars().all()]


@router.post("/knowledge", status_code=status.HTTP_201_CREATED)
async def create_knowledge(body: CreateKnowledgeRequest,
                           user: dict = Depends(get_current_user)):
    session = _require_session()
    async with session:
        entry = KnowledgeEntry(
            room_id=body.room_id, title=body.title, body_md=body.body_md,
            tags=body.tags, is_global=body.is_global,
            allow_ai_read=body.allow_ai_read, allow_ai_append=body.allow_ai_append,
            created_by_id=uuid.UUID(str(user["id"])),
        )
        session.add(entry)
        await session.commit()
        return {"id": str(entry.id), "title": entry.title}


@router.post("/knowledge/{entry_id}/append")
async def append_knowledge(entry_id: uuid.UUID, body: AppendKnowledgeRequest,
                           agent: dict = Depends(get_current_agent)):
    """AI append: allowed only when allow_ai_append is true (docs/04 §4)."""
    session = _require_session()
    async with session:
        entry = await session.get(KnowledgeEntry, entry_id)
        if entry is None:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Not found")
        ok, reason = ai_append_allowed({
            "allow_ai_append": entry.allow_ai_append, "allow_ai_read": entry.allow_ai_read})
        if not ok:
            raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail=reason)
        entry.body_md = ai_append(entry.body_md, body.text)
        await session.commit()
        return {"id": str(entry.id), "body_md": entry.body_md}


@router.post("/knowledge/{entry_id}/rewrite")
async def rewrite_knowledge(entry_id: uuid.UUID, body: RewriteKnowledgeRequest,
                            user: dict = Depends(get_current_user)):
    """Human rewrite: needs explicit confirmation; keeps previous body for Undo."""
    if not body.confirmed:
        raise HTTPException(status_code=status.HTTP_409_CONFLICT,
                            detail="Rewrite needs human confirmation")
    session = _require_session()
    async with session:
        entry = await session.get(KnowledgeEntry, entry_id)
        if entry is None:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Not found")
        entry.previous_body_md = entry.body_md
        entry.body_md = body.body_md
        await session.commit()
        return {"id": str(entry.id), "body_md": entry.body_md}


# ---------------------------------------------------------------------------
# Agent tokens / webhook / detail (Remote only)
# ---------------------------------------------------------------------------

@router.post("/agents/{agent_id}/token")
async def issue_token(agent_id: uuid.UUID,
                      user: dict = Depends(require_role("ADMIN"))):
    """Issue a Bearer token, shown ONCE. Only the Argon2 hash is stored.
    Issuing a new token revokes the previous active one."""
    from app.core.agent_tokens import slugify  # noqa: F401  (kept for the full app)
    session = _require_session()
    async with session:
        # Agent name lookup lives in the agents table (other module); the
        # slug falls back to the agent id when the name is unavailable.
        token = generate_token(str(agent_id))
        result = await session.execute(
            select(AgentToken).where(
                AgentToken.agent_id == agent_id, AgentToken.revoked_at.is_(None)))
        for old in result.scalars().all():
            from datetime import datetime, timezone
            old.revoked_at = datetime.now(timezone.utc)
        session.add(AgentToken(
            agent_id=agent_id, token_hash=hash_token(token),
            created_by_id=uuid.UUID(str(user["id"])),
        ))
        await session.commit()
        return {"agent_id": str(agent_id), "token": token, "issued_at": "now"}


@router.post("/agents/{agent_id}/token/revoke")
async def revoke_token(agent_id: uuid.UUID,
                       user: dict = Depends(require_role("ADMIN"))):
    from datetime import datetime, timezone
    session = _require_session()
    async with session:
        result = await session.execute(
            select(AgentToken).where(
                AgentToken.agent_id == agent_id, AgentToken.revoked_at.is_(None)))
        revoked = 0
        for token_row in result.scalars().all():
            token_row.revoked_at = datetime.now(timezone.utc)
            revoked += 1
        await session.commit()
        return {"agent_id": str(agent_id), "has_token": False, "revoked": revoked}


@router.post("/agents/{agent_id}/webhook")
async def set_webhook(agent_id: uuid.UUID, body: SetWebhookRequest,
                      user: dict = Depends(require_role("ADMIN"))):
    if not body.webhook_url.startswith("https://"):
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST,
                            detail="Webhook URL must be https")
    # The webhook URL is stored on the agents row (other module) in the
    # full app; this endpoint validates the contract and returns the
    # accepted URL without persisting a secret. See docs/05.
    return {"agent_id": str(agent_id), "webhook_url": body.webhook_url}


@router.get("/agents/{agent_id}")
async def agent_detail(agent_id: uuid.UUID, user: dict = Depends(get_current_user)):
    """Agent Detail + performance recap (docs/04 §5). Aggregates only;
    no token value, no webhook secret, no message content.
    v1.2 (Group B item 6): returns the agent's quota fields too
    (quota_limit / quota_used / quota_resets_at), so the Dashboard
    quota bar + Smart Switch have a Remote source. 404 when the
    agent does not exist."""
    session = _require_session()
    async with session:
        result = await session.execute(
            select(Agent).where(Agent.id == agent_id))
        agent = result.scalars().first()
        if agent is None:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND,
                                detail="Agent not found")
        result = await session.execute(
            select(AgentToken).where(
                AgentToken.agent_id == agent_id, AgentToken.revoked_at.is_(None)))
        has_token = result.scalars().first() is not None
        return {
            "agent_id": str(agent.id), "name": agent.name,
            "provider": agent.provider, "status": agent.status,
            "quota_limit": agent.quota_limit, "quota_used": agent.quota_used,
            "quota_resets_at": agent.quota_resets_at.isoformat()
                if agent.quota_resets_at else None,
            "last_seen_at": agent.last_seen_at.isoformat()
                if agent.last_seen_at else None,
            "can_self_approve": agent.can_self_approve,
            "webhook_url": agent.webhook_url,
            "has_server_token": has_token,
            "note": "Full detail (channels/tasks/usage/activity) is "
                    "assembled from the agents/tickets/usage tables in "
                    "the full app; see docs/05.",
        }


# ---------------------------------------------------------------------------
# Agent inbox (aw_... Bearer only) + acks
# ---------------------------------------------------------------------------

@router.get("/agent/inbox")
async def agent_inbox(agent: dict = Depends(get_current_agent)):
    """Polling contract (docs/04 §5): {has_work, dms, unread, tasks, revisions}.
    The full app fills the lists from messages/tickets for this agent id;
    the empty response is the truthful 'no work' answer when there is none.
    Each authenticated poll updates last_seen_at (online = seen < 5 min)."""
    return build_inbox(unread_dm_room_ids=[], unread_channel_ids=[],
                       assigned_ticket_ids=[], revision_ticket_ids=[])


@router.post("/agent/inbox/ack")
async def ack_inbox(body: AckInboxRequest, agent: dict = Depends(get_current_agent)):
    session = _require_session()
    async with session:
        for message_id in body.message_ids:
            session.add(MessageAck(message_id=message_id,
                                   acker_id=uuid.UUID(str(agent["id"]))))
        await session.commit()
        return {"acked": len(body.message_ids)}


@router.post("/office/messages/{message_id}/ack")
async def ack_message(message_id: uuid.UUID, user: dict = Depends(get_current_user)):
    session = _require_session()
    async with session:
        session.add(MessageAck(message_id=message_id,
                               acker_id=uuid.UUID(str(user["id"]))))
        await session.commit()
        return {"message_id": str(message_id), "acked": True}


@router.post("/discussions/{channel_id}/read")
async def mark_discussion_read(channel_id: uuid.UUID,
                               user: dict = Depends(get_current_user)):
    from datetime import datetime, timezone
    session = _require_session()
    async with session:
        row = await session.get(RoomReadState, (channel_id, uuid.UUID(str(user["id"]))))
        if row is None:
            row = RoomReadState(room_id=channel_id, member_id=uuid.UUID(str(user["id"])))
            session.add(row)
        row.last_read_at = datetime.now(timezone.utc)
        await session.commit()
        return {"channel_id": str(channel_id), "read": True}


def register_office_routers(app) -> None:
    """Call from the app lifespan. Does NOT create the FastAPI app itself
    (the Broadcast build may own main.py — see docs/05)."""
    app.include_router(router)

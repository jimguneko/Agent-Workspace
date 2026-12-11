"""SQLAlchemy models: Office / queue / briefing / knowledge / agent tokens.

Docs/04 §2, §3, §4, §5. Follows the broadcast.py / usage.py pattern:
import Base from app.models.base, fall back to a local base so the file
is importable standalone. No secret is stored in plaintext anywhere
here: agent tokens are stored as Argon2 hashes only (see
app/core/agent_tokens.py); webhook secrets live in server env.
"""
from __future__ import annotations

import uuid

from sqlalchemy import (
    JSON, Boolean, Column, DateTime, ForeignKey, Integer, String, Text, Time,
    UniqueConstraint, func,
)
from sqlalchemy.dialects.postgresql import ARRAY, UUID
from sqlalchemy.orm import relationship

try:
    from app.models.base import Base
except ImportError:  # pragma: no cover - standalone / test import
    from sqlalchemy.orm import declarative_base
    Base = declarative_base()


class Ticket(Base):
    """Ticket. State machine (docs/04 §2.1):
    open -> claimed -> in_progress -> blocked -> review -> done -> stamped.
    is_queued is a FLAG, not a state (KontenHub 'Queued')."""
    __tablename__ = "tickets"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    room_id = Column(UUID(as_uuid=True), ForeignKey("rooms.id", ondelete="CASCADE"),
                     nullable=False, index=True)
    title = Column(String(300), nullable=False)
    description = Column(Text, nullable=False, default="")
    state = Column(String(20), nullable=False, default="open", index=True)
    assignee_id = Column(UUID(as_uuid=True), nullable=True, index=True)
    assignee_type = Column(String(10), nullable=True)  # agent | human
    created_by_id = Column(UUID(as_uuid=True), ForeignKey("users.id"), nullable=False)
    is_queued = Column(Boolean, nullable=False, default=False, index=True)
    queued_at = Column(DateTime(timezone=True), nullable=True)
    # v1.2 (Group A item 7): set when the ticket first reaches DONE —
    # avg open→done stats. NULL until then, never invented.
    completed_at = Column(DateTime(timezone=True), nullable=True)
    created_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)
    updated_at = Column(DateTime(timezone=True), server_default=func.now(),
                        onupdate=func.now(), nullable=False)


class Message(Base):
    """Chat message. reply_to_id = inline quoted reply (docs/04 §1.3).
    The same-room rule for quotes is enforced in the API layer."""
    __tablename__ = "messages"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    room_id = Column(UUID(as_uuid=True), ForeignKey("rooms.id", ondelete="CASCADE"),
                     nullable=False, index=True)
    sender_id = Column(UUID(as_uuid=True), nullable=False)
    sender_name = Column(String(200), nullable=False, default="")
    sender_type = Column(String(10), nullable=False, default="human")  # human|agent|system
    body = Column(Text, nullable=False)
    reply_to_id = Column(UUID(as_uuid=True), ForeignKey("messages.id", ondelete="SET NULL"),
                         nullable=True, index=True)
    mention_target_ids = Column(ARRAY(String).with_variant(JSON, "sqlite"), nullable=False, default=list)
    created_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False, index=True)


class MessageAck(Base):
    __tablename__ = "message_acks"

    message_id = Column(UUID(as_uuid=True), ForeignKey("messages.id", ondelete="CASCADE"),
                        primary_key=True)
    acker_id = Column(UUID(as_uuid=True), primary_key=True)
    acked_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)


class TicketApprover(Base):
    """Delegated approve rights for one ticket (docs/04 §2.2)."""
    __tablename__ = "ticket_approvers"

    ticket_id = Column(UUID(as_uuid=True), ForeignKey("tickets.id", ondelete="CASCADE"),
                       primary_key=True)
    approver_id = Column(UUID(as_uuid=True), primary_key=True)
    granted_by_id = Column(UUID(as_uuid=True), nullable=False)
    granted_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)


class RoomApprover(Base):
    """Room-level delegated approve rights (docs/04 §2.2)."""
    __tablename__ = "room_approvers"

    room_id = Column(UUID(as_uuid=True), ForeignKey("rooms.id", ondelete="CASCADE"),
                     primary_key=True)
    user_or_agent_id = Column(UUID(as_uuid=True), primary_key=True)
    scope = Column(String(20), nullable=False, default="ticket")  # ticket|broadcast|all
    granted_by_id = Column(UUID(as_uuid=True), nullable=False)
    granted_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)


class JobQueue(Base):
    """FIFO queue (docs/04 §2.4). max_attempts=3 total, back-off 1m/5m/15m."""
    __tablename__ = "job_queue"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    ticket_id = Column(UUID(as_uuid=True), ForeignKey("tickets.id", ondelete="CASCADE"),
                       nullable=False, index=True)
    attempts = Column(Integer, nullable=False, default=0)
    max_attempts = Column(Integer, nullable=False, default=3)
    status = Column(String(20), nullable=False, default="queued", index=True)  # queued|running|failed|done
    next_retry_at = Column(DateTime(timezone=True), nullable=True)
    last_error = Column(String(120), nullable=True)  # short code only
    created_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)
    updated_at = Column(DateTime(timezone=True), server_default=func.now(),
                        onupdate=func.now(), nullable=False)


class KnowledgeEntry(Base):
    """Shared Knowledge (docs/04 §4). room_id NULL = global entry."""
    __tablename__ = "knowledge_entries"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    room_id = Column(UUID(as_uuid=True), ForeignKey("rooms.id", ondelete="CASCADE"),
                     nullable=True, index=True)
    title = Column(String(300), nullable=False)
    body_md = Column(Text, nullable=False)
    tags = Column(ARRAY(String).with_variant(JSON, "sqlite"), nullable=False, default=list)
    is_global = Column(Boolean, nullable=False, default=False, index=True)
    allow_ai_read = Column(Boolean, nullable=False, default=True)
    allow_ai_append = Column(Boolean, nullable=False, default=False)
    created_by_id = Column(UUID(as_uuid=True), nullable=False)
    updated_at = Column(DateTime(timezone=True), server_default=func.now(),
                        onupdate=func.now(), nullable=False)
    previous_body_md = Column(Text, nullable=True)  # Undo support


class BriefingSchedule(Base):
    """Morning Briefing schedule (docs/04 §3). One row per room."""
    __tablename__ = "briefing_schedules"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    room_id = Column(UUID(as_uuid=True), ForeignKey("rooms.id", ondelete="CASCADE"),
                     nullable=False, unique=True)
    enabled = Column(Boolean, nullable=False, default=False)
    time_wib = Column(Time, nullable=False)  # default 08:00, set in migration
    timezone = Column(String(50), nullable=False, default="Asia/Jakarta")
    last_run_at = Column(DateTime(timezone=True), nullable=True)


class AgentToken(Base):
    """Agent Bearer token (docs/04 §5). token_hash only — the token value
    is shown once at issuance and never stored. One active token per
    agent in MVP (issuing a new one revokes the old)."""
    __tablename__ = "agent_tokens"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    agent_id = Column(UUID(as_uuid=True), ForeignKey("agents.id", ondelete="CASCADE"),
                      nullable=False, index=True)
    token_hash = Column(String(255), nullable=False)  # Argon2 hash
    created_by_id = Column(UUID(as_uuid=True), nullable=False)
    created_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)
    revoked_at = Column(DateTime(timezone=True), nullable=True)
    last_used_at = Column(DateTime(timezone=True), nullable=True)

    __table_args__ = (
        UniqueConstraint("agent_id", "revoked_at", name="uq_agent_active_token"),
    )


class RoomMember(Base):
    """Room membership. Needed for DM idempotency (same pair -> same DM)
    and for @all / @channel expansion. member_type: human | agent."""
    __tablename__ = "room_members"

    room_id = Column(UUID(as_uuid=True), ForeignKey("rooms.id", ondelete="CASCADE"),
                     primary_key=True)
    member_id = Column(UUID(as_uuid=True), primary_key=True)
    member_type = Column(String(10), nullable=False, default="human")
    role = Column(String(20), nullable=False, default="member")  # room role
    joined_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)


class RoomReadState(Base):
    """Per-member read state for discussions (POST /discussions/{channel}/read)."""
    __tablename__ = "room_read_state"

    room_id = Column(UUID(as_uuid=True), ForeignKey("rooms.id", ondelete="CASCADE"),
                     primary_key=True)
    member_id = Column(UUID(as_uuid=True), primary_key=True)
    last_read_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)

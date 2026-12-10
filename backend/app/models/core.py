"""Core registry tables: users, agents, rooms.

These three tables were referenced by foreign keys (broadcasts.sender_id,
tickets.created_by_id, agent_tokens.agent_id, tickets.room_id,
messages.room_id, room_members.room_id) but had no SQLAlchemy model —
``Base.metadata.create_all`` failed with NoReferencedTableError and no
dev database could be created. The models below are deliberately
minimal: they exist so the FKs resolve and so the dev SQLite database
can be created. Columns mirror the Android Room entities
(``AgentEntity`` / ``RoomEntity``) where they overlap.

The full auth service (Room PIN login, Argon2 + lockout) will extend
``User``; the agents module will extend ``Agent``. No secret is stored
here: provider API keys live in server env / Android Keystore, agent
Bearer tokens live as Argon2 hashes in ``agent_tokens`` only.
"""
from __future__ import annotations

import uuid

from sqlalchemy import Boolean, Column, DateTime, ForeignKey, Integer, String, Time, func
from sqlalchemy.dialects.postgresql import UUID

try:
    from app.models.base import Base
except ImportError:  # pragma: no cover - standalone / test import
    from sqlalchemy.orm import declarative_base

    Base = declarative_base()


class User(Base):
    """Human user (room member / approver). Role: ADMIN | MEMBER | REVIEWER | MODERATOR."""

    __tablename__ = "users"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    role = Column(String(20), nullable=False, default="member")
    created_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)


class Agent(Base):
    """Registered AI agent (mirrors Android AgentEntity)."""

    __tablename__ = "agents"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    name = Column(String(200), nullable=False)
    email_or_id = Column(String(200), nullable=False, default="")
    provider = Column(String(20), nullable=False, default="CUSTOM")
    status = Column(String(20), nullable=False, default="offline")
    quota_limit = Column(Integer, nullable=True)
    quota_used = Column(Integer, nullable=False, default=0)
    quota_resets_at = Column(DateTime(timezone=True), nullable=True)
    last_seen_at = Column(DateTime(timezone=True), nullable=True)
    can_self_approve = Column(Boolean, nullable=False, default=False)
    webhook_url = Column(String(500), nullable=True)
    created_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)


class Room(Base):
    """Office channel / DM (mirrors Android RoomEntity)."""

    __tablename__ = "rooms"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    name = Column(String(200), nullable=False)
    channel_type = Column(String(20), nullable=False, default="GENERAL")
    is_dm = Column(Boolean, nullable=False, default=False)
    co_manager_agent_id = Column(UUID(as_uuid=True), ForeignKey("agents.id"), nullable=True)
    briefing_enabled = Column(Boolean, nullable=False, default=False)
    briefing_time_wib = Column(Time, nullable=True)
    created_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)

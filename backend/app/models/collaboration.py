"""SQLAlchemy models: collaboration runs + steps (v1.2, Group B item 5).

Mirrors the Android Room entities in
``data/local/entity/CollaborationEntity.kt`` (Room v4) and the SQL in
``database/migrations/005_v12_collaboration.sql``.

The backend persists runs + steps recorded by the Solo client; it does
not execute steps itself (no per-agent adapter dispatch on the server
yet — same as the queue ``run_job`` placeholder). Step outputs are
real adapter replies recorded by the client, or NULL; a failed step
keeps its short error code, never an invented reply.
"""
from __future__ import annotations

import uuid

from sqlalchemy import Column, DateTime, ForeignKey, Integer, String, Text, func
from sqlalchemy.dialects.postgresql import UUID

try:
    from app.models.base import Base
except ImportError:  # pragma: no cover - standalone / test import
    from sqlalchemy.orm import declarative_base
    Base = declarative_base()


class CollaborationRun(Base):
    """One collaboration run: mode commander|a2a_relay|parallel|review."""

    __tablename__ = "collaboration_runs"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    room_id = Column(UUID(as_uuid=True), ForeignKey("rooms.id", ondelete="CASCADE"),
                     nullable=False, index=True)
    mode = Column(String(20), nullable=False, index=True)
    commander_id = Column(UUID(as_uuid=True), nullable=True)
    task = Column(Text, nullable=False)
    rounds = Column(Integer, nullable=False, default=2)
    max_revisions = Column(Integer, nullable=False, default=2)
    status = Column(String(20), nullable=False, default="running", index=True)
    summary = Column(Text, nullable=True)
    ticket_id = Column(UUID(as_uuid=True), nullable=True)
    created_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)
    updated_at = Column(DateTime(timezone=True), server_default=func.now(),
                        onupdate=func.now(), nullable=False)


class CollaborationStep(Base):
    """One step of a run: agent + label + status + real output / error code."""

    __tablename__ = "collaboration_steps"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    run_id = Column(UUID(as_uuid=True), ForeignKey("collaboration_runs.id", ondelete="CASCADE"),
                    nullable=False, index=True)
    agent_id = Column(UUID(as_uuid=True), nullable=False)
    agent_name = Column(String(200), nullable=False, default="")
    label = Column(String(200), nullable=False, default="")
    status = Column(String(20), nullable=False, default="pending")
    output = Column(Text, nullable=True)
    error = Column(String(120), nullable=True)  # short code only
    created_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)
    updated_at = Column(DateTime(timezone=True), server_default=func.now(),
                        onupdate=func.now(), nullable=False)

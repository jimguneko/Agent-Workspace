"""SQLAlchemy models: broadcasts + broadcast_recipients (doc 03 §1)."""
from __future__ import annotations

import uuid

from sqlalchemy import Column, DateTime, ForeignKey, String, Text, func
from sqlalchemy.dialects.postgresql import UUID
from sqlalchemy.orm import relationship

# Base is defined in app/models/base.py in the full app; fall back to a
# local declarative base so this file is importable standalone.
try:
    from app.models.base import Base
except ImportError:  # pragma: no cover - standalone / test import
    from sqlalchemy.orm import declarative_base
    Base = declarative_base()


class Broadcast(Base):
    __tablename__ = "broadcasts"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    room_id = Column(UUID(as_uuid=True), ForeignKey("rooms.id", ondelete="CASCADE"), nullable=False, index=True)
    sender_id = Column(UUID(as_uuid=True), ForeignKey("users.id", ondelete="CASCADE"), nullable=False)
    body = Column(Text, nullable=False)  # max 2000 chars, enforced in broadcast_rules
    created_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)

    recipients = relationship("BroadcastRecipient", back_populates="broadcast",
                              cascade="all, delete-orphan")


class BroadcastRecipient(Base):
    __tablename__ = "broadcast_recipients"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    broadcast_id = Column(UUID(as_uuid=True), ForeignKey("broadcasts.id", ondelete="CASCADE"), nullable=False, index=True)
    agent_id = Column(UUID(as_uuid=True), ForeignKey("agents.id", ondelete="CASCADE"), nullable=False, index=True)
    status = Column(String(20), nullable=False, default="queued")  # queued/sent/failed/acknowledged
    error = Column(String(120), nullable=True)  # short code only, never a key/body
    delivered_at = Column(DateTime(timezone=True), nullable=True)

    broadcast = relationship("Broadcast", back_populates="recipients")

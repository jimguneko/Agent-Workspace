"""Room PIN authentication, 5-attempt/15-min lockout, and issued room session tokens."""
from __future__ import annotations

import uuid

from sqlalchemy import Boolean, Column, DateTime, ForeignKey, String, func
from sqlalchemy.dialects.postgresql import UUID

try:
    from app.models.base import Base
except ImportError:  # pragma: no cover
    from sqlalchemy.orm import declarative_base

    Base = declarative_base()


class RoomPin(Base):
    """Argon2id hash of a room's 4-digit join PIN (never stored in plaintext)."""

    __tablename__ = "room_pins"

    room_id = Column(UUID(as_uuid=True), ForeignKey("rooms.id", ondelete="CASCADE"), primary_key=True)
    pin_hash = Column(String(255), nullable=False)
    updated_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)


class RoomJoinAttempt(Base):
    """Tracks failed PIN attempts for the 5-failures-in-15-minutes lockout policy."""

    __tablename__ = "room_join_attempts"

    id = Column(String(36), primary_key=True, default=lambda: str(uuid.uuid4()))
    room_key = Column(String(64), nullable=False, index=True)
    client_key = Column(String(128), nullable=False, index=True)
    succeeded = Column(Boolean, nullable=False, default=False)
    attempted_at = Column(DateTime(timezone=True), nullable=False)


class RoomSession(Base):
    """Server-issued human Bearer session token (stored strictly as Argon2id hash)."""

    __tablename__ = "room_sessions"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    room_id = Column(UUID(as_uuid=True), ForeignKey("rooms.id", ondelete="CASCADE"), nullable=False)
    user_id = Column(UUID(as_uuid=True), ForeignKey("users.id", ondelete="CASCADE"), nullable=False)
    role = Column(String(20), nullable=False, default="MEMBER")
    token_hash = Column(String(255), nullable=False)
    revoked_at = Column(DateTime(timezone=True), nullable=True)
    created_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)

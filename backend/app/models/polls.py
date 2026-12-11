"""SQLAlchemy models: polls + poll votes (v1.2, Group B item 11).

Mirrors the Android Room entities in
``data/local/entity/PollEntity.kt`` (Room v5) and the SQL in
``database/migrations/006_v12_polls.sql``.

One vote per voter: UNIQUE (poll_id, voter_id) — a changed vote
replaces the row (the API upserts), never a second row. Votes store
counts only (voter id + option index); no message or token text.
"""
from __future__ import annotations

import uuid

from sqlalchemy import (
    JSON, Boolean, Column, DateTime, ForeignKey, Integer, String, Text,
    UniqueConstraint, func,
)
from sqlalchemy.dialects.postgresql import ARRAY, UUID

try:
    from app.models.base import Base
except ImportError:  # pragma: no cover - standalone / test import
    from sqlalchemy.orm import declarative_base
    Base = declarative_base()


class Poll(Base):
    """A simple poll in a room: question + 2–5 options, optional close."""

    __tablename__ = "polls"

    id = Column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    room_id = Column(UUID(as_uuid=True), ForeignKey("rooms.id", ondelete="CASCADE"),
                     nullable=False, index=True)
    question = Column(String(500), nullable=False)
    options = Column(ARRAY(String).with_variant(JSON, "sqlite"), nullable=False, default=list)
    created_by_id = Column(UUID(as_uuid=True), nullable=False)
    closes_at = Column(DateTime(timezone=True), nullable=True)
    status = Column(String(20), nullable=False, default="open", index=True)  # open|closed
    created_at = Column(DateTime(timezone=True), server_default=func.now(), nullable=False)


class PollVote(Base):
    """One vote. UNIQUE (poll_id, voter_id): changeable until close."""

    __tablename__ = "poll_votes"

    poll_id = Column(UUID(as_uuid=True), ForeignKey("polls.id", ondelete="CASCADE"),
                     primary_key=True)
    voter_id = Column(UUID(as_uuid=True), primary_key=True)
    voter_type = Column(String(10), nullable=False, default="human")  # human|agent
    option_index = Column(Integer, nullable=False)
    voted_at = Column(DateTime(timezone=True), server_default=func.now(),
                      onupdate=func.now(), nullable=False)

    __table_args__ = (
        UniqueConstraint("poll_id", "voter_id", name="uq_poll_voter"),
    )

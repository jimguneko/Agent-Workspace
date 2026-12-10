"""SQLAlchemy models: agent_usage_daily + keep-alive columns (doc 03 §2-3).

Keep-alive is stored on the agent row (per-agent) — the global toggle
is a server setting, not a per-agent column. Counts only: no message
text, no prompt/completion text, ever.
"""
from __future__ import annotations

from sqlalchemy import Boolean, Column, Date, DateTime, ForeignKey, Integer
from sqlalchemy.dialects.postgresql import UUID

try:
    from app.models.base import Base
except ImportError:  # pragma: no cover
    from sqlalchemy.orm import declarative_base
    Base = declarative_base()


class AgentUsageDaily(Base):
    __tablename__ = "agent_usage_daily"

    agent_id = Column(UUID(as_uuid=True), ForeignKey("agents.id", ondelete="CASCADE"),
                      primary_key=True)
    day = Column(Date, primary_key=True)
    messages_sent = Column(Integer, nullable=False, default=0)
    messages_received = Column(Integer, nullable=False, default=0)
    tokens_in = Column(Integer, nullable=False, default=0)
    tokens_out = Column(Integer, nullable=False, default=0)
    api_calls = Column(Integer, nullable=False, default=0)
    errors = Column(Integer, nullable=False, default=0)
    total_response_ms = Column(Integer, nullable=False, default=0)
    last_active_at = Column(DateTime(timezone=True), nullable=True)


class AgentKeepAlive(Base):
    """Per-agent keep-alive settings. Table: agent_settings.

    Kept as its own model (not a column on agents) so toggling
    keep-alive never rewrites the agent row.
    """
    __tablename__ = "agent_settings"

    agent_id = Column(UUID(as_uuid=True), ForeignKey("agents.id", ondelete="CASCADE"),
                      primary_key=True)
    keep_alive_enabled = Column(Boolean, nullable=False, default=False)
    keep_alive_interval_minutes = Column(Integer, nullable=False, default=0)  # 0/15/30/60

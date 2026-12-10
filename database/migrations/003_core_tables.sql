-- 003_core_tables.sql — users / agents / rooms.
-- These tables were referenced by foreign keys in 001/002 (broadcasts.sender_id,
-- tickets.created_by_id, agent_tokens.agent_id, tickets.room_id, messages.room_id)
-- but never created. Run after 001 and 002 on Postgres deploys.
-- (Dev SQLite uses Base.metadata.create_all from app/main.py instead.)

CREATE TABLE IF NOT EXISTS users (
    id UUID PRIMARY KEY,
    role VARCHAR(20) NOT NULL DEFAULT 'member',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS agents (
    id UUID PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    email_or_id VARCHAR(200) NOT NULL DEFAULT '',
    provider VARCHAR(20) NOT NULL DEFAULT 'CUSTOM',
    status VARCHAR(20) NOT NULL DEFAULT 'offline',
    quota_limit INTEGER,
    quota_used INTEGER NOT NULL DEFAULT 0,
    quota_resets_at TIMESTAMPTZ,
    last_seen_at TIMESTAMPTZ,
    can_self_approve BOOLEAN NOT NULL DEFAULT FALSE,
    webhook_url VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS rooms (
    id UUID PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    channel_type VARCHAR(20) NOT NULL DEFAULT 'GENERAL',
    is_dm BOOLEAN NOT NULL DEFAULT FALSE,
    co_manager_agent_id UUID REFERENCES agents(id),
    briefing_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    briefing_time_wib TIME,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

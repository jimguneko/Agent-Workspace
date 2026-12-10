-- 001_broadcast_monitor_keepalive.sql
-- Broadcast + Monitor + Keep-Alive (doc 03 §1-3).
-- Assumes tables agents(id UUID), rooms(id UUID), users(id UUID) already exist.
-- Idempotent: safe to re-run.
-- Apply: psql "$DATABASE_URL" -f database/001_broadcast_monitor_keepalive.sql

CREATE TABLE IF NOT EXISTS broadcasts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    room_id UUID NOT NULL REFERENCES rooms(id) ON DELETE CASCADE,
    sender_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    body TEXT NOT NULL CHECK (char_length(body) BETWEEN 1 AND 2000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_broadcasts_room_created ON broadcasts(room_id, created_at DESC);

CREATE TABLE IF NOT EXISTS broadcast_recipients (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    broadcast_id UUID NOT NULL REFERENCES broadcasts(id) ON DELETE CASCADE,
    agent_id UUID NOT NULL REFERENCES agents(id) ON DELETE CASCADE,
    status TEXT NOT NULL DEFAULT 'queued'
        CHECK (status IN ('queued','sent','failed','acknowledged')),
    error VARCHAR(120),
    delivered_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_broadcast_recipients_broadcast ON broadcast_recipients(broadcast_id);
CREATE INDEX IF NOT EXISTS idx_broadcast_recipients_agent ON broadcast_recipients(agent_id);

-- Counts only. No message text, no prompt/completion text.
CREATE TABLE IF NOT EXISTS agent_usage_daily (
    agent_id UUID NOT NULL REFERENCES agents(id) ON DELETE CASCADE,
    day DATE NOT NULL,
    messages_sent BIGINT NOT NULL DEFAULT 0 CHECK (messages_sent >= 0),
    messages_received BIGINT NOT NULL DEFAULT 0 CHECK (messages_received >= 0),
    tokens_in BIGINT NOT NULL DEFAULT 0 CHECK (tokens_in >= 0),
    tokens_out BIGINT NOT NULL DEFAULT 0 CHECK (tokens_out >= 0),
    api_calls BIGINT NOT NULL DEFAULT 0 CHECK (api_calls >= 0),
    errors BIGINT NOT NULL DEFAULT 0 CHECK (errors >= 0),
    total_response_ms BIGINT NOT NULL DEFAULT 0 CHECK (total_response_ms >= 0),
    last_active_at TIMESTAMPTZ,
    PRIMARY KEY (agent_id, day)
);
CREATE INDEX IF NOT EXISTS idx_agent_usage_daily_day ON agent_usage_daily(day);

CREATE TABLE IF NOT EXISTS agent_settings (
    agent_id UUID PRIMARY KEY REFERENCES agents(id) ON DELETE CASCADE,
    keep_alive_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    keep_alive_interval_minutes INT NOT NULL DEFAULT 0
        CHECK (keep_alive_interval_minutes IN (0, 15, 30, 60))
);

-- Keep-alive heartbeat target. Default OFF is enforced in app code
-- (agent_settings.keep_alive_enabled = FALSE); this column only
-- records the last successful heartbeat.
ALTER TABLE agents ADD COLUMN IF NOT EXISTS last_seen_at TIMESTAMPTZ;

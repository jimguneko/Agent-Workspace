-- Migration 002: Office / ticket queue / morning briefing / knowledge / agent tokens
-- Docs/04 (KontenHub integration). Applies on top of 001 (core + broadcast).
-- Safe to re-run: uses IF NOT EXISTS / DO blocks for the ALTERs.
-- Secrets: agent tokens are Argon2 hashes only (token_hash); the token
-- value is never stored. Webhook secrets live in server env, never here.

BEGIN;

-- Rooms: channel type, DM flag, co-manager (@ai target), briefing flags.
ALTER TABLE rooms ADD COLUMN IF NOT EXISTS channel_type TEXT NOT NULL DEFAULT 'general'
    CHECK (channel_type IN ('general', 'project', 'announcement'));
ALTER TABLE rooms ADD COLUMN IF NOT EXISTS is_dm BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE rooms ADD COLUMN IF NOT EXISTS co_manager_agent_id UUID REFERENCES agents(id) ON DELETE SET NULL;
ALTER TABLE rooms ADD COLUMN IF NOT EXISTS briefing_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE rooms ADD COLUMN IF NOT EXISTS briefing_time_wib TIME NOT NULL DEFAULT '08:00';

-- Agents: self-approve flag (default FALSE, 4-eyes) + webhook URL (https only, app-enforced).
ALTER TABLE agents ADD COLUMN IF NOT EXISTS can_self_approve BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE agents ADD COLUMN IF NOT EXISTS webhook_url TEXT;

-- Messages: inline quoted reply.
ALTER TABLE messages ADD COLUMN IF NOT EXISTS reply_to_id UUID REFERENCES messages(id) ON DELETE SET NULL;
ALTER TABLE messages ADD COLUMN IF NOT EXISTS mention_target_ids TEXT[] NOT NULL DEFAULT '{}';
CREATE INDEX IF NOT EXISTS idx_messages_reply_to ON messages(reply_to_id);

-- Tickets: queue flag (NOT a state) + queued timestamp.
ALTER TABLE tickets ADD COLUMN IF NOT EXISTS is_queued BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE tickets ADD COLUMN IF NOT EXISTS queued_at TIMESTAMPTZ;
CREATE INDEX IF NOT EXISTS idx_tickets_queued ON tickets(is_queued) WHERE is_queued;

-- Room membership (DM idempotency, @all/@channel expansion).
CREATE TABLE IF NOT EXISTS room_members (
    room_id UUID NOT NULL REFERENCES rooms(id) ON DELETE CASCADE,
    member_id UUID NOT NULL,
    member_type TEXT NOT NULL DEFAULT 'human' CHECK (member_type IN ('human', 'agent')),
    role TEXT NOT NULL DEFAULT 'member',
    joined_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (room_id, member_id)
);

CREATE TABLE IF NOT EXISTS message_acks (
    message_id UUID NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    acker_id UUID NOT NULL,
    acked_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (message_id, acker_id)
);

CREATE TABLE IF NOT EXISTS ticket_approvers (
    ticket_id UUID NOT NULL REFERENCES tickets(id) ON DELETE CASCADE,
    approver_id UUID NOT NULL,
    granted_by_id UUID NOT NULL,
    granted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (ticket_id, approver_id)
);

CREATE TABLE IF NOT EXISTS room_approvers (
    room_id UUID NOT NULL REFERENCES rooms(id) ON DELETE CASCADE,
    user_or_agent_id UUID NOT NULL,
    scope TEXT NOT NULL DEFAULT 'ticket' CHECK (scope IN ('ticket', 'broadcast', 'all')),
    granted_by_id UUID NOT NULL,
    granted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (room_id, user_or_agent_id)
);

CREATE TABLE IF NOT EXISTS job_queue (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ticket_id UUID NOT NULL REFERENCES tickets(id) ON DELETE CASCADE,
    attempts INT NOT NULL DEFAULT 0,
    max_attempts INT NOT NULL DEFAULT 3,
    status TEXT NOT NULL DEFAULT 'queued' CHECK (status IN ('queued', 'running', 'failed', 'done')),
    next_retry_at TIMESTAMPTZ,
    last_error VARCHAR(120),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_job_queue_due ON job_queue(created_at) WHERE status = 'queued';

CREATE TABLE IF NOT EXISTS knowledge_entries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    room_id UUID REFERENCES rooms(id) ON DELETE CASCADE, -- NULL = global
    title TEXT NOT NULL,
    body_md TEXT NOT NULL,
    tags TEXT[] NOT NULL DEFAULT '{}',
    is_global BOOLEAN NOT NULL DEFAULT FALSE,
    allow_ai_read BOOLEAN NOT NULL DEFAULT TRUE,
    allow_ai_append BOOLEAN NOT NULL DEFAULT FALSE,
    created_by_id UUID NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    previous_body_md TEXT
);
CREATE INDEX IF NOT EXISTS idx_knowledge_room ON knowledge_entries(room_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS briefing_schedules (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    room_id UUID NOT NULL UNIQUE REFERENCES rooms(id) ON DELETE CASCADE,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    time_wib TIME NOT NULL DEFAULT '08:00',
    timezone TEXT NOT NULL DEFAULT 'Asia/Jakarta',
    last_run_at TIMESTAMPTZ
);

-- Agent Bearer tokens: hash only, shown once at issuance, revocable.
CREATE TABLE IF NOT EXISTS agent_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_id UUID NOT NULL REFERENCES agents(id) ON DELETE CASCADE,
    token_hash VARCHAR(255) NOT NULL,
    created_by_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    revoked_at TIMESTAMPTZ,
    last_used_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_agent_tokens_active ON agent_tokens(agent_id) WHERE revoked_at IS NULL;

CREATE TABLE IF NOT EXISTS room_read_state (
    room_id UUID NOT NULL REFERENCES rooms(id) ON DELETE CASCADE,
    member_id UUID NOT NULL,
    last_read_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (room_id, member_id)
);

COMMIT;

-- 005 — v1.2 (Group B, item 5, docs/13)
--   * collaboration_runs / collaboration_steps: group-chat collaboration
--     modes (Commander Delegation, A2A Relay, Parallel Discussion,
--     Review Flow). Mirrors Android Room v4 entities.
--   * The backend persists runs + steps recorded by the Solo client;
--     it does not execute steps (no per-agent adapter dispatch on the
--     server yet). Step outputs are real adapter replies, or NULL.
-- Re-runnable (IF NOT EXISTS).

CREATE TABLE IF NOT EXISTS collaboration_runs (
    id UUID PRIMARY KEY,
    room_id UUID NOT NULL REFERENCES rooms(id) ON DELETE CASCADE,
    mode VARCHAR(20) NOT NULL CHECK (mode IN ('commander', 'a2a_relay', 'parallel', 'review')),
    commander_id UUID,
    task TEXT NOT NULL CHECK (char_length(task) BETWEEN 1 AND 2000),
    rounds INT NOT NULL DEFAULT 2 CHECK (rounds BETWEEN 1 AND 3),
    max_revisions INT NOT NULL DEFAULT 2,
    status VARCHAR(20) NOT NULL DEFAULT 'running'
        CHECK (status IN ('running', 'done', 'failed')),
    summary TEXT,
    ticket_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_collaboration_runs_room ON collaboration_runs (room_id);
CREATE INDEX IF NOT EXISTS idx_collaboration_runs_created ON collaboration_runs (created_at);

CREATE TABLE IF NOT EXISTS collaboration_steps (
    id UUID PRIMARY KEY,
    run_id UUID NOT NULL REFERENCES collaboration_runs(id) ON DELETE CASCADE,
    agent_id UUID NOT NULL,
    agent_name VARCHAR(200) NOT NULL DEFAULT '',
    label VARCHAR(200) NOT NULL DEFAULT '',
    status VARCHAR(20) NOT NULL DEFAULT 'pending'
        CHECK (status IN ('pending', 'running', 'done', 'failed')),
    output TEXT,
    error VARCHAR(120),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_collaboration_steps_run ON collaboration_steps (run_id);
CREATE INDEX IF NOT EXISTS idx_collaboration_steps_created ON collaboration_steps (created_at);

-- 006 — v1.2 (Group B, item 11, docs/13)
--   * polls / poll_votes: simple polls (question + 2–5 options,
--     optional closes_at). Mirrors Android Room v5 entities.
--   * One vote per voter: UNIQUE (poll_id, voter_id) — a changed vote
--     replaces the row, never a second row.
-- Re-runnable (IF NOT EXISTS).

CREATE TABLE IF NOT EXISTS polls (
    id UUID PRIMARY KEY,
    room_id UUID NOT NULL REFERENCES rooms(id) ON DELETE CASCADE,
    question VARCHAR(500) NOT NULL CHECK (char_length(question) BETWEEN 1 AND 500),
    options JSONB NOT NULL,
    created_by_id UUID NOT NULL,
    closes_at TIMESTAMPTZ,
    status VARCHAR(20) NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'closed')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_polls_room ON polls (room_id);
CREATE INDEX IF NOT EXISTS idx_polls_created ON polls (created_at);

CREATE TABLE IF NOT EXISTS poll_votes (
    poll_id UUID NOT NULL REFERENCES polls(id) ON DELETE CASCADE,
    voter_id UUID NOT NULL,
    voter_type VARCHAR(10) NOT NULL DEFAULT 'human' CHECK (voter_type IN ('human', 'agent')),
    option_index INT NOT NULL,
    voted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (poll_id, voter_id)
);
CREATE INDEX IF NOT EXISTS idx_poll_votes_poll ON poll_votes (poll_id);

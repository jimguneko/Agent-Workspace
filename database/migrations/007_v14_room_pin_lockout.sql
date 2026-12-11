-- v1.4: Argon2 Room PIN credentials, 5-attempt/15-min lockout log, and issued Room session tokens
CREATE TABLE IF NOT EXISTS room_pins (
    room_id UUID PRIMARY KEY REFERENCES rooms(id) ON DELETE CASCADE,
    pin_hash VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS room_join_attempts (
    id VARCHAR(36) PRIMARY KEY,
    room_key VARCHAR(64) NOT NULL,
    client_key VARCHAR(128) NOT NULL,
    succeeded BOOLEAN NOT NULL DEFAULT FALSE,
    attempted_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_room_join_attempts_room_client
    ON room_join_attempts (room_key, client_key, attempted_at);

CREATE TABLE IF NOT EXISTS room_sessions (
    id UUID PRIMARY KEY,
    room_id UUID NOT NULL REFERENCES rooms(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role VARCHAR(20) NOT NULL DEFAULT 'MEMBER',
    token_hash VARCHAR(255) NOT NULL,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

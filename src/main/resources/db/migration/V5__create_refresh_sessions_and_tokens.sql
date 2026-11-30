CREATE TABLE refresh_sessions (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL,
    last_activity_at timestamptz NOT NULL,
    absolute_expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    revocation_reason text,
    CHECK (created_at <= last_activity_at AND last_activity_at < absolute_expires_at),
    CHECK ((revoked_at IS NULL) = (revocation_reason IS NULL))
);
CREATE INDEX ix_refresh_sessions_user ON refresh_sessions (user_id);
CREATE INDEX ix_refresh_sessions_expiry ON refresh_sessions (absolute_expires_at);

CREATE TABLE refresh_tokens (
    id uuid PRIMARY KEY,
    session_id uuid NOT NULL REFERENCES refresh_sessions(id) ON DELETE CASCADE,
    token_digest bytea NOT NULL UNIQUE CHECK (octet_length(token_digest) = 32),
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    consumed_at timestamptz,
    revoked_at timestamptz,
    replaced_by_token_id uuid,
    UNIQUE (session_id, id),
    FOREIGN KEY (session_id, replaced_by_token_id) REFERENCES refresh_tokens(session_id, id),
    CHECK (created_at < expires_at),
    CHECK (consumed_at IS NOT NULL OR replaced_by_token_id IS NULL)
);
CREATE UNIQUE INDEX uq_refresh_tokens_current ON refresh_tokens (session_id)
    WHERE consumed_at IS NULL AND revoked_at IS NULL;

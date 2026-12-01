CREATE TABLE password_reset_attempts (
    user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    challenge_id uuid NOT NULL UNIQUE REFERENCES verification_challenges(id) ON DELETE CASCADE,
    browser_digest bytea NOT NULL CHECK (octet_length(browser_digest) = 32),
    expires_at timestamptz NOT NULL,
    authorization_digest bytea UNIQUE CHECK (octet_length(authorization_digest) = 32)
);
CREATE INDEX ix_password_reset_attempts_expiry ON password_reset_attempts (expires_at);

CREATE TABLE password_reset_audit (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id),
    occurred_at timestamptz NOT NULL
);
CREATE INDEX ix_password_reset_audit_user ON password_reset_audit (user_id);

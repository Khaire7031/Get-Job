CREATE TABLE google_auth_attempts (
    proof_digest bytea PRIMARY KEY CHECK (octet_length(proof_digest) = 32),
    expires_at timestamptz NOT NULL,
    otp_digest bytea CHECK (octet_length(otp_digest) = 32),
    failed_attempts integer NOT NULL DEFAULT 0 CHECK (failed_attempts BETWEEN 0 AND 5)
);

CREATE INDEX ix_google_auth_attempts_expiry ON google_auth_attempts (expires_at);

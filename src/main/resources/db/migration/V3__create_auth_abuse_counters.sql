CREATE TABLE auth_abuse_counters (
    bucket_key bytea PRIMARY KEY CHECK (octet_length(bucket_key) = 32),
    expires_at timestamptz NOT NULL,
    request_count integer NOT NULL CHECK (request_count > 0)
);

CREATE INDEX ix_auth_abuse_counters_expiry ON auth_abuse_counters (expires_at);
CREATE INDEX ix_verification_challenges_delivery
    ON verification_challenges (user_id, purpose, created_at DESC);

ALTER TABLE users
    ADD COLUMN registration_digest bytea,
    ADD COLUMN registration_expires_at timestamptz,
    ADD COLUMN registration_challenge_id uuid,
    ADD CONSTRAINT ck_users_registration_attempt CHECK (
        (registration_digest IS NULL AND registration_expires_at IS NULL AND registration_challenge_id IS NULL)
        OR (registration_digest IS NOT NULL AND octet_length(registration_digest) = 32
            AND registration_expires_at IS NOT NULL AND registration_challenge_id IS NOT NULL
            AND status = 'PENDING_VERIFICATION' AND role = 'CANDIDATE')
    );

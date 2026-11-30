CREATE TABLE users (
    id uuid PRIMARY KEY,
    full_name varchar(480) NOT NULL,
    email varchar(254) NOT NULL,
    normalized_email varchar(254) COLLATE "C" NOT NULL,
    password_hash text,
    role text NOT NULL CHECK (role IN ('CANDIDATE', 'ADMIN')),
    status text NOT NULL CHECK (status IN ('PENDING_VERIFICATION', 'ACTIVE', 'DISABLED')),
    email_verified_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_users_normalized_email UNIQUE (normalized_email),
    CHECK (status <> 'ACTIVE' OR email_verified_at IS NOT NULL),
    CHECK (status <> 'PENDING_VERIFICATION' OR email_verified_at IS NULL)
);

CREATE TABLE user_identities (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    provider text NOT NULL CHECK (provider = 'GOOGLE'),
    provider_subject varchar(255) NOT NULL CHECK (length(provider_subject) > 0),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (provider, provider_subject),
    UNIQUE (user_id, provider)
);

CREATE TABLE verification_challenges (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    purpose text NOT NULL CHECK (purpose IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET')),
    challenge_digest bytea NOT NULL CHECK (octet_length(challenge_digest) = 32),
    expires_at timestamptz NOT NULL,
    attempt_count integer NOT NULL DEFAULT 0,
    max_attempts integer NOT NULL CHECK (max_attempts > 0),
    consumed_at timestamptz,
    invalidated_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (attempt_count BETWEEN 0 AND max_attempts),
    CHECK (expires_at > created_at)
);

CREATE INDEX ix_verification_challenges_user ON verification_challenges (user_id);
CREATE INDEX ix_verification_challenges_expiry ON verification_challenges (expires_at);
CREATE UNIQUE INDEX uq_verification_challenges_open
    ON verification_challenges (user_id, purpose)
    WHERE consumed_at IS NULL AND invalidated_at IS NULL;

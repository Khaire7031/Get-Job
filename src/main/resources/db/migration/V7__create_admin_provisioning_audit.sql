CREATE TABLE admin_provisioning_audit (
    id uuid PRIMARY KEY,
    target_user_id uuid NOT NULL REFERENCES users(id),
    event_type text NOT NULL CHECK (event_type = 'PROMOTE_ADMIN'),
    previous_role text NOT NULL CHECK (previous_role = 'CANDIDATE'),
    new_role text NOT NULL CHECK (new_role = 'ADMIN'),
    source text NOT NULL CHECK (source = 'OWNER_CLI'),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX ix_admin_provisioning_audit_target ON admin_provisioning_audit(target_user_id, created_at);

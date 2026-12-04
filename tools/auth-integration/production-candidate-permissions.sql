-- Run as the schema owner on an approved target only, with ON_ERROR_STOP enabled.
-- Capture the no-grant and read-only baseline before using the paired rollback.
-- Existing CONNECT and public schema USAGE are prerequisites. No sequences are used.
BEGIN;

-- Candidate registration supplies role explicitly. Enforce the allowed value
-- at the database boundary as well as in the application.
DO $$
BEGIN
    IF EXISTS (SELECT FROM pg_class WHERE oid = 'public.users'::regclass AND relrowsecurity)
       OR EXISTS (SELECT FROM pg_policy WHERE polrelid = 'public.users'::regclass) THEN
        RAISE EXCEPTION 'Existing users row policies require a separate review';
    END IF;
END
$$;
ALTER TABLE public.users ENABLE ROW LEVEL SECURITY;
CREATE POLICY gjn_candidate_users ON public.users
    TO gjn_production_runtime
    USING (role = 'CANDIDATE') WITH CHECK (role = 'CANDIDATE');

GRANT SELECT (id, full_name, email, normalized_email, password_hash, role, status, email_verified_at,
              registration_digest, registration_expires_at, registration_challenge_id),
      INSERT (id, full_name, email, normalized_email, password_hash, role, status),
      UPDATE (full_name, email, password_hash, status, email_verified_at, updated_at, registration_digest,
              registration_expires_at, registration_challenge_id)
ON public.users TO gjn_production_runtime;

GRANT SELECT (id, user_id, purpose, challenge_digest, created_at, expires_at, max_attempts,
              attempt_count, consumed_at, invalidated_at),
      INSERT (id, user_id, purpose, challenge_digest, created_at, expires_at, max_attempts),
      UPDATE (attempt_count, consumed_at, invalidated_at)
ON public.verification_challenges TO gjn_production_runtime;

GRANT SELECT (bucket_key, expires_at, request_count), INSERT (bucket_key, expires_at, request_count),
      UPDATE (expires_at, request_count)
ON public.auth_abuse_counters TO gjn_production_runtime;

GRANT SELECT (id, user_id, last_activity_at, absolute_expires_at, revoked_at),
      INSERT (id, user_id, created_at, last_activity_at, absolute_expires_at),
      UPDATE (last_activity_at, revoked_at, revocation_reason)
ON public.refresh_sessions TO gjn_production_runtime;

GRANT SELECT (id, session_id, token_digest, expires_at, consumed_at, revoked_at),
      INSERT (id, session_id, token_digest, created_at, expires_at),
      UPDATE (consumed_at, revoked_at, replaced_by_token_id)
ON public.refresh_tokens TO gjn_production_runtime;

GRANT SELECT (user_id, challenge_id, browser_digest, expires_at, authorization_digest),
      INSERT (user_id, challenge_id, browser_digest, expires_at),
      UPDATE (challenge_id, browser_digest, expires_at, authorization_digest), DELETE
ON public.password_reset_attempts TO gjn_production_runtime;

-- Use a database-scoped role setting. Existing service connections must reconnect
-- before the changed default takes effect.
DO $$
BEGIN
    EXECUTE format('ALTER ROLE gjn_production_runtime IN DATABASE %I SET default_transaction_read_only = off',
                   current_database());
END
$$;

DO $$
BEGIN
    IF has_schema_privilege('gjn_production_runtime', 'public', 'CREATE')
       OR has_database_privilege('gjn_production_runtime', current_database(), 'CREATE')
       OR has_any_column_privilege('gjn_production_runtime', 'public.job_posts', 'SELECT,INSERT,UPDATE,REFERENCES')
       OR has_table_privilege('gjn_production_runtime', 'public.job_posts', 'DELETE,TRUNCATE,TRIGGER')
       OR has_column_privilege('gjn_production_runtime', 'public.users', 'role', 'UPDATE')
       OR has_any_column_privilege('gjn_production_runtime', 'public.admin_provisioning_audit', 'SELECT,INSERT,UPDATE,REFERENCES')
       OR has_any_column_privilege('gjn_production_runtime', 'public.password_reset_audit', 'SELECT,INSERT,UPDATE,REFERENCES')
       OR has_any_column_privilege('gjn_production_runtime', 'public.user_identities', 'SELECT,INSERT,UPDATE,REFERENCES')
       OR has_any_column_privilege('gjn_production_runtime', 'public.google_auth_attempts', 'SELECT,INSERT,UPDATE,REFERENCES')
       OR has_table_privilege('gjn_production_runtime', 'public.google_auth_attempts', 'DELETE,TRUNCATE,TRIGGER')
       OR EXISTS (
           SELECT FROM pg_roles WHERE rolname = 'gjn_production_runtime'
           AND (rolsuper OR rolcreaterole OR rolcreatedb OR rolreplication OR rolbypassrls)
       ) THEN
        RAISE EXCEPTION 'Unexpected runtime privileges';
    END IF;
END
$$;

COMMIT;

-- Inventory effective column grants without exposing business data.
SELECT columns.table_name, columns.column_name, privileges.privilege
FROM information_schema.columns
CROSS JOIN (VALUES ('SELECT'), ('INSERT'), ('UPDATE')) AS privileges(privilege)
WHERE columns.table_schema = 'public'
  AND has_column_privilege('gjn_production_runtime',
                           format('%I.%I', columns.table_schema, columns.table_name),
                           columns.column_name, privileges.privilege)
ORDER BY columns.table_name, columns.column_name, privileges.privilege;

-- On a fresh connection using the runtime login, check role and write default.
-- Expected: gjn_production_runtime, off.
-- SELECT current_user, current_setting('default_transaction_read_only');

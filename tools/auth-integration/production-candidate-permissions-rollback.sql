-- Run only after approval against the captured no-grant, RLS-disabled,
-- database-scoped read-only baseline.
-- Drain candidate traffic first. This transaction does not remove application rows.
BEGIN;

REVOKE SELECT (id, full_name, email, normalized_email, password_hash, role, status, email_verified_at,
              registration_digest, registration_expires_at, registration_challenge_id),
      INSERT (id, full_name, email, normalized_email, password_hash, role, status),
      UPDATE (full_name, email, password_hash, status, email_verified_at, updated_at, registration_digest,
              registration_expires_at, registration_challenge_id)
ON public.users FROM gjn_production_runtime;
REVOKE SELECT (id, user_id, purpose, challenge_digest, created_at, expires_at, max_attempts,
              attempt_count, consumed_at, invalidated_at),
      INSERT (id, user_id, purpose, challenge_digest, created_at, expires_at, max_attempts),
      UPDATE (attempt_count, consumed_at, invalidated_at)
ON public.verification_challenges FROM gjn_production_runtime;
REVOKE SELECT (bucket_key, expires_at, request_count), INSERT (bucket_key, expires_at, request_count),
      UPDATE (expires_at, request_count)
ON public.auth_abuse_counters FROM gjn_production_runtime;
REVOKE SELECT (id, user_id, last_activity_at, absolute_expires_at, revoked_at),
      INSERT (id, user_id, created_at, last_activity_at, absolute_expires_at),
      UPDATE (last_activity_at, revoked_at, revocation_reason)
ON public.refresh_sessions FROM gjn_production_runtime;
REVOKE SELECT (id, session_id, token_digest, expires_at, consumed_at, revoked_at),
      INSERT (id, session_id, token_digest, created_at, expires_at),
      UPDATE (consumed_at, revoked_at, replaced_by_token_id)
ON public.refresh_tokens FROM gjn_production_runtime;
REVOKE SELECT (user_id, challenge_id, browser_digest, expires_at, authorization_digest),
      INSERT (user_id, challenge_id, browser_digest, expires_at),
      UPDATE (challenge_id, browser_digest, expires_at, authorization_digest), DELETE
ON public.password_reset_attempts FROM gjn_production_runtime;

DROP POLICY gjn_candidate_users ON public.users;
ALTER TABLE public.users DISABLE ROW LEVEL SECURITY;
ALTER ROLE gjn_production_runtime IN DATABASE neondb SET default_transaction_read_only = on;
COMMIT;

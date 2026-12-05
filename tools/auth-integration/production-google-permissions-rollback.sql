-- Disable Google Sign-In and drain in-flight Google requests before running as schema owner.
BEGIN;

REVOKE SELECT (proof_digest, expires_at, otp_digest, failed_attempts),
       INSERT (proof_digest, expires_at, otp_digest), UPDATE (failed_attempts), DELETE
ON public.google_auth_attempts FROM gjn_production_runtime;

REVOKE SELECT (user_id, provider, provider_subject), INSERT (id, user_id, provider, provider_subject)
ON public.user_identities FROM gjn_production_runtime;
DROP POLICY gjn_candidate_google_identities ON public.user_identities;
ALTER TABLE public.user_identities DISABLE ROW LEVEL SECURITY;

REVOKE INSERT (email_verified_at) ON public.users FROM gjn_production_runtime;

COMMIT;

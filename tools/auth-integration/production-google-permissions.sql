-- Run as schema owner on the approved target with ON_ERROR_STOP enabled.
BEGIN;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT FROM pg_class c JOIN pg_policy p ON p.polrelid = c.oid
        WHERE c.oid = 'public.users'::regclass AND c.relrowsecurity AND p.polname = 'gjn_candidate_users'
    ) OR EXISTS (
        SELECT FROM pg_roles WHERE rolname = 'gjn_production_runtime'
        AND (rolsuper OR rolbypassrls OR rolcreaterole OR rolcreatedb OR rolreplication)
    ) OR EXISTS (
        SELECT FROM pg_class c WHERE c.oid IN ('public.users'::regclass, 'public.user_identities'::regclass,
                'public.google_auth_attempts'::regclass)
        AND pg_has_role('gjn_production_runtime', c.relowner, 'MEMBER')
    ) OR EXISTS (
        SELECT FROM pg_class c WHERE c.oid IN ('public.user_identities'::regclass, 'public.google_auth_attempts'::regclass)
        AND (c.relrowsecurity OR EXISTS (SELECT FROM pg_policy p WHERE p.polrelid = c.oid)
             OR has_any_column_privilege('gjn_production_runtime', c.oid, 'SELECT,INSERT,UPDATE,REFERENCES')
             OR has_table_privilege('gjn_production_runtime', c.oid, 'DELETE,TRUNCATE,TRIGGER'))
    ) OR has_column_privilege('gjn_production_runtime', 'public.users', 'email_verified_at', 'INSERT') THEN
        RAISE EXCEPTION 'Unexpected candidate or Google permission baseline';
    END IF;
END
$$;

GRANT INSERT (email_verified_at) ON public.users TO gjn_production_runtime;

ALTER TABLE public.user_identities ENABLE ROW LEVEL SECURITY;
CREATE POLICY gjn_candidate_google_identities ON public.user_identities
    TO gjn_production_runtime
    USING (provider = 'GOOGLE' AND EXISTS (
        SELECT FROM public.users u WHERE u.id = user_identities.user_id AND u.role = 'CANDIDATE'
    ))
    WITH CHECK (provider = 'GOOGLE' AND EXISTS (
        SELECT FROM public.users u WHERE u.id = user_identities.user_id AND u.role = 'CANDIDATE'
    ));

GRANT SELECT (user_id, provider, provider_subject), INSERT (id, user_id, provider, provider_subject)
ON public.user_identities TO gjn_production_runtime;

-- Attempts contain HMAC digests, expiry and a counter, with no account or mailbox column.
-- DELETE serves both atomic consumption and expiry cleanup.
GRANT SELECT (proof_digest, expires_at, otp_digest, failed_attempts),
      INSERT (proof_digest, expires_at, otp_digest), UPDATE (failed_attempts), DELETE
ON public.google_auth_attempts TO gjn_production_runtime;

COMMIT;

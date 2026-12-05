-- Read-only catalog inventory. Compare against the candidate baseline and Google grant script.
BEGIN READ ONLY;

SELECT tablename, policyname, roles, cmd, qual, with_check
FROM pg_policies
WHERE schemaname = 'public' AND tablename IN ('users', 'user_identities', 'google_auth_attempts')
ORDER BY tablename, policyname;

SELECT c.relname AS table_name, c.relrowsecurity,
       pg_has_role('gjn_production_runtime', c.relowner, 'MEMBER') AS runtime_can_assume_owner,
       has_table_privilege('gjn_production_runtime', c.oid, 'DELETE') AS can_delete,
       has_table_privilege('gjn_production_runtime', c.oid, 'TRUNCATE,TRIGGER') AS unexpected_table_access
FROM pg_class c
WHERE c.oid IN ('public.users'::regclass, 'public.user_identities'::regclass, 'public.google_auth_attempts'::regclass)
ORDER BY c.relname;

SELECT table_name, column_name, privilege
FROM information_schema.columns
CROSS JOIN (VALUES ('SELECT'), ('INSERT'), ('UPDATE'), ('REFERENCES')) AS privileges(privilege)
WHERE table_schema = 'public' AND table_name IN ('users', 'user_identities', 'google_auth_attempts')
AND has_column_privilege('gjn_production_runtime', format('%I.%I', table_schema, table_name), column_name, privilege)
ORDER BY table_name, column_name, privilege;

SELECT rolcanlogin, rolsuper, rolcreaterole, rolcreatedb, rolreplication, rolbypassrls,
       has_schema_privilege(rolname, 'public', 'CREATE') AS can_create_in_schema,
       has_database_privilege(rolname, current_database(), 'CREATE') AS can_create_in_database
FROM pg_roles WHERE rolname = 'gjn_production_runtime';

COMMIT;

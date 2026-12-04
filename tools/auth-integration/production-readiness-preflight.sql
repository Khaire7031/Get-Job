-- Run only after approval and authenticated Neon endpoint verification.
-- psql -X -v ON_ERROR_STOP=1 -v expected_role=<approved-login> -f <this-file>
BEGIN READ ONLY;
SET LOCAL statement_timeout = '20s';
SET LOCAL lock_timeout = '2s';
SET LOCAL search_path = pg_catalog;

SELECT current_database() = 'neondb'
       AND current_user = :'expected_role' AND session_user = :'expected_role'
       AND current_setting('transaction_read_only') = 'on'
       AND to_regnamespace('public') IS NOT NULL AS identity_ok \gset
\if :identity_ok
\else
-- Force psql to fail with ON_ERROR_STOP and release the transaction.
SELECT 1 / 0 AS unexpected_database_role_or_schema;
\endif

SELECT current_database(), current_user, session_user, current_setting('server_version'),
       current_setting('default_transaction_read_only'),
       (SELECT ssl FROM pg_stat_ssl WHERE pid = pg_backend_pid()) AS server_side_tls;

SELECT n.nspname, c.relname, c.relkind, pg_get_userbyid(c.relowner) AS owner,
       c.relrowsecurity, c.relforcerowsecurity,
       CASE WHEN c.relkind IN ('r', 'm') THEN pg_total_relation_size(c.oid) END AS total_bytes,
       has_table_privilege('gjn_production_runtime', c.oid, 'DELETE,TRUNCATE,TRIGGER') AS runtime_mutation,
       has_any_column_privilege('gjn_production_runtime', c.oid, 'SELECT,INSERT,UPDATE,REFERENCES') AS runtime_columns
FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname !~ '^pg_' AND n.nspname <> 'information_schema'
  AND c.relkind IN ('r', 'p', 'v', 'm', 'f')
ORDER BY n.nspname, c.relname;

SELECT schemaname, tablename, indexname, indexdef
FROM pg_indexes WHERE schemaname = 'public' ORDER BY tablename, indexname;
SELECT c.relname AS table_name, con.conname, con.contype, con.convalidated
FROM pg_constraint con JOIN pg_class c ON c.oid = con.conrelid
WHERE con.connamespace = 'public'::regnamespace ORDER BY c.relname, con.conname;
SELECT tablename, policyname, roles, cmd, qual, with_check
FROM pg_policies WHERE schemaname = 'public' ORDER BY tablename, policyname;

SELECT rolname, rolsuper, rolcreaterole, rolcreatedb, rolreplication, rolbypassrls,
       has_database_privilege(rolname, current_database(), 'CONNECT') AS db_connect,
       has_database_privilege(rolname, current_database(), 'CREATE') AS db_create,
       has_schema_privilege(rolname, 'public', 'USAGE') AS schema_usage,
       has_schema_privilege(rolname, 'public', 'CREATE') AS schema_create
FROM pg_roles WHERE rolname IN ('gjn_production_runtime', current_user);
SELECT d.datname, entry AS runtime_read_only_setting
FROM pg_db_role_setting s
JOIN pg_database d ON d.oid = s.setdatabase
JOIN pg_roles r ON r.oid = s.setrole
CROSS JOIN LATERAL unnest(s.setconfig) entry
WHERE d.datname = current_database() AND r.rolname = 'gjn_production_runtime'
  AND entry LIKE 'default_transaction_read_only=%';
SELECT r.rolname AS reachable_role
FROM pg_roles r WHERE r.rolname <> 'gjn_production_runtime'
  AND pg_has_role('gjn_production_runtime', r.oid, 'MEMBER') ORDER BY r.rolname;
SELECT nspname, has_schema_privilege('gjn_production_runtime', oid, 'CREATE') AS runtime_create
FROM pg_namespace WHERE nspname !~ '^pg_' AND nspname <> 'information_schema'
  AND has_schema_privilege('gjn_production_runtime', oid, 'USAGE,CREATE') ORDER BY nspname;
SELECT c.table_name, c.column_name, p.privilege
FROM information_schema.columns c
CROSS JOIN (VALUES ('SELECT'), ('INSERT'), ('UPDATE'), ('REFERENCES')) AS p(privilege)
WHERE c.table_schema = 'public'
  AND has_column_privilege('gjn_production_runtime',
      format('%I.%I', c.table_schema, c.table_name), c.column_name, p.privilege)
ORDER BY c.table_name, c.column_name, p.privilege;

SELECT to_regclass('public.flyway_schema_history') IS NOT NULL AS has_history \gset
\if :has_history
SELECT installed_rank, version, description, type, script, checksum, success
FROM public.flyway_schema_history ORDER BY installed_rank;
\else
\echo Flyway history missing. Stop the migration plan and investigate.
\endif

-- Returns counts only, for existing tables visible to this read-only login.
SELECT format('SELECT %L AS table_name, count(*) AS row_count FROM %I.%I;',
              c.relname, n.nspname, c.relname)
FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p')
  AND has_table_privilege(c.oid, 'SELECT')
ORDER BY c.relname
\gexec
ROLLBACK;

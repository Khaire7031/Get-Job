# Neon staging and migration guide

## Existing production target for the first Render service

The owner selected the existing production branch for GJN-DEPLOY-BE-002-A. The dedicated staging procedure below is the earlier design and is reserved for a future owner-approved environment. Do not apply its branch creation or synthetic data workflow to production.

Verify the exact production project, branch ID, non-pooled endpoint, database and both SQL identities before inventorying catalogs. Enforce a read-only transaction and bound statement and lock waits. Inspect application schema, known table aggregates, migration history and effective role permissions. Keep production credentials process-local. Use a separate approved migration credential and retain startup Flyway off. Treat an unexpected history gap, checksum mismatch, populated schema without history or insufficient permissions as a stop condition.

Before any approved write, recheck recovery availability and capture a private pre-change timestamp and sanitized baseline. Assess the effective point-in-time window and operational recovery time with the owner. A restore can supersede intervening writes and requires separate authorization. The approved plan may use an encrypted owner-managed backup if the observed restore window is insufficient. Compare versioned schema metadata and aggregate counts before and after the approved migration.

Run Flyway `info` and `validate` with the approved schema, release-pinned scripts and verified TLS. Use only explicitly approved pending versions, and capture actual results. Preserve SQL files V1–V10. The runtime role needs CONNECT, schema USAGE and only the permissions demonstrated necessary by Hibernate metadata validation for the health-only service. Audit inherited and PUBLIC privileges and exclude schema ownership, DDL, role administration, migration history writes and table mutations. [Production milestone](../codex-evidence/GJN-DEPLOY-BE-002-A.md) · [Flyway validation](https://documentation.red-gate.com/flyway/reference/commands/validate)

The approved production migration applied V1–V10 and post-migration validation passed. `gjn_production_runtime` has CONNECT and schema USAGE, defaults to read-only in `neondb`, and has no table grants. The existing PUBLIC database TEMP grant was observed and left in place. Use the owner-only credential for future separately approved migrations. Review the currently available recovery window before future changes. The pre-change point documented for this run is time-sensitive.

## Owner preflight for GJN-DEPLOY-BE-002

1. Confirm the project and branch map in the authenticated Neon console against the owner inventory and the [disposable integration plan](../testing/authentication-integration-test-plan.md). Obtain explicit authorization for the new target and each write. The current milestone used the supplied project map and repository documentation. Live mappings remain unverified.
2. Create a dedicated long-lived staging branch with an empty application schema using a synthetic parent or an approved empty source. A normal data-bearing branch can inherit rows. Exclude production, development and the disposable auth integration target by independent branch and endpoint mapping. Keep staging free of real candidate and recruiter data.
3. Record the approved branch, direct endpoint hostname, database and schema, expected current/session role for each credential, and staging-specific private marker. Use a marker managed independently of migration scripts. Query it read-only before each migration or operational change. Stop if endpoint, database, role, marker or TLS differs. Keep mappings and marker in the owner vault or private evidence.
4. Use verified TLS with the direct endpoint. The application expects `jdbc:postgresql://<direct-host>/<database>?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory`. Check the actual migration runner's Java trust and hostname validation too. Escalate certificate issues to the owner without weakening TLS or changing trust stores. A direct endpoint suits the four-connection budget and avoids transaction-pooler semantics. A pooled runtime endpoint needs separate compatibility and isolation review. [pgJDBC TLS](https://jdbc.postgresql.org/documentation/ssl/) · [Neon pooling](https://neon.com/docs/connect/connection-pooling)

| Role | Scope |
| --- | --- |
| Staging migrator | Temporary owner-controlled access to connect and own/alter objects in the application schema and maintain Flyway history. Keep it out of Render. Scope schema creation if needed. No access to production or dev. |
| Staging Stage A runtime | Non-owner with CONNECT and application-schema USAGE. Grant the minimum object metadata visibility needed by Hibernate. Verify validation with this exact role. If table visibility requires grants, use narrowly scoped SELECT only. No DDL, write privileges, migration history changes or role grants. Audit inherited and PUBLIC grants, schema creation and role memberships. |
| Future authenticated runtime | Add only reviewed per-table and sequence permissions needed by approved flows. Use independent production credentials and repeat the complete review before any production operation. |

## Owner-run migration from a trusted workstation

Use the approved release checkout and a separately approved Flyway CLI and PostgreSQL driver comparable to the packaged application versions. Confirm schema/role preflight with an approved verifying PostgreSQL client using the exact direct host. On a fresh staging database, record a recovery point and run `info` to confirm expected history/target. For existing staging, compare applied versions and checksums to the approved release and verify any pending migrations are the expected ones. Investigate differences first. [Flyway CLI](https://documentation.red-gate.com/flyway/reference/usage/command-line)

Inject `FLYWAY_URL`, `FLYWAY_USER` and `FLYWAY_PASSWORD` in a dedicated process using secret storage or secure input. Clear them after use. Set the approved default schema and pin the checkout path. For an approved V1–V10 release run the following from that checkout. Record sanitized outcomes and pause on any unexpected result.

```sh
flyway -locations=filesystem:src/main/resources/db/migration -defaultSchema=public -cleanDisabled=true -baselineOnMigrate=false -target=10 info
flyway -locations=filesystem:src/main/resources/db/migration -defaultSchema=public -cleanDisabled=true -baselineOnMigrate=false -target=10 migrate
flyway -locations=filesystem:src/main/resources/db/migration -defaultSchema=public -cleanDisabled=true -baselineOnMigrate=false -target=10 validate
flyway -locations=filesystem:src/main/resources/db/migration -defaultSchema=public -cleanDisabled=true -baselineOnMigrate=false -target=10 info
```

Use `public` only if it is the independently confirmed application schema for the release. Inspect the schema history for successful V1–V10 and expected checksums. Verify target identity and runtime grants with the exact runtime role. Start the application through the acceptance plan to verify Hibernate metadata validation. Flyway is disabled at application startup in staging and production. Render Free does not provide a paid pre-deploy command. [Render deploy steps](https://render.com/docs/deploys)

### Recovery

Confirm the project's current restore window and take an approved encrypted backup or Neon restore point where the plan permits. Record UTC time, source, validation state and release commit. Rehearse restoring into a separate approved branch, verify role grants, TLS, schema and synthetic invariants, then decide whether to repoint the service with owner approval. A rollback to the previous application image works only when its expected schema is compatible. A data/schema restore can discard writes after the recovery point. Compare recovery objectives before proceeding. Never run Flyway clean or blindly repair failed history. Reconcile state with the intended release first. [Neon restore](https://neon.com/docs/postgres/backup-restore/branch-restore)

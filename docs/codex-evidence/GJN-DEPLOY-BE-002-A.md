# GJN-DEPLOY-BE-002-A · Existing Neon production database preparation

## Owner decision and scope

The owner selected the existing production branch for the first health-only Render service to avoid maintaining an additional environment. Development and disposable integration remain separate. The current approval covers read-only inspection and local preparation. Production DDL, role changes, restore operations, Render deployment and Git publication require separate decisions.

Backend `main` started clean at `4b5f5da767e1fda73d85a1a4dbcf26c325f42ccd`, tracking the configured GitHub origin. V1–V10 match that baseline. The frontend remained clean. Codex manually read and applied the repository skills for requirements, implementation assessment, defensive security, QA, PostgreSQL inspection, evidence and publication review. Native skill invocation was unavailable. No disposable integration launcher or production application startup was used.

## Observed read-only baseline

| Check | Evidence |
| --- | --- |
| Neon control plane | Cached authenticated CLI with project-scoped API GETs verified the approved project, PostgreSQL 18, the exact production branch and both excluded branch IDs. Three branches and a six-hour configured history window were observed. Exact provider identifiers and endpoint details were kept in the private scope and owner handoff. |
| Compute and database | Verified the direct production read-write endpoint and the target database `neondb`. Its owner was the only application login at the time of inspection. |
| JDBC identity | Rechecked the project, branch IDs and direct hostname through authenticated metadata and matched the scoped connection metadata. JDBC used `sslmode=verify-full` with the existing Java trust store. The expected database, current and session roles, PostgreSQL 18 and read-only transaction all matched. The database backend `pg_stat_ssl` flag was false. Client-to-endpoint TLS passed. The backend flag does not independently establish the proxy-to-compute transport. |
| Schema and aggregates | One non-system schema. No expected application tables and no other non-system tables. No application rows were returned or inferred from provider storage size. No `public.flyway_schema_history`. No applied checksum rows exist to compare. |
| Flyway 12.11.0 | The packaged engine ran `info` and `validateWithResult` with database-enforced read-only sessions and no default callbacks. `public` contained zero relations, sequences, functions or data types. `info` returned 0 applied and V1–V10 pending. Validation reported only `RESOLVED_VERSIONED_MIGRATION_NOT_APPLIED` for ten versions. This is the expected pre-migration failure. The successful probe took 41.88 seconds including target pinning. |
| Role permissions | SQL catalog observed one application login. The inspected owner has database and public schema CREATE privileges and membership in Neon’s admin role. No independently usable restricted runtime login was found. |

The initial CLI list shape did not satisfy the branch assertions. Project-scoped API GETs provided the required fields in 7 seconds. The first SQL wrapper stopped on Windows PowerShell handling of suppressed CLI debug output. A retry stopped when the backend SSL flag failed the initial composite assertion. A diagnostic retry used the same verified JDBC TLS requirements and reported individual identity flags. Only after identity and database read-only assertions passed did it inspect catalogs. That attempt took 10.66 seconds including control-plane pinning. Two Flyway wrapper attempts stopped on local PowerShell quoting. The corrected attempt completed. Credentials stayed process-local and no applicant records were queried.

## Approval proposal

The proposed write target is the same pinned direct production endpoint and `neondb.public`. Approve V1–V10 together only after reconfirming the empty baseline and recovery position. V1 creates jobs. V2–V8 create or extend authentication, identity, session and audit tables and indexes. V9 adds a job version with a zero default. V10 adds nullable reviewed public-content columns. The release scripts contain no explicit row DML or table drops. Schema locks and a partial multi-migration release remain possible. With no application tables observed, expected application row impact is zero. This is a preflight assessment.

1. Recheck control-plane identity, direct TLS, database and migration owner. Capture a private pre-change UTC timestamp, confirm that it is within the effective recoverable window, and record the metadata baseline. If recovery cannot be established, stop and agree on an encrypted owner-managed backup and recovery path. Confirm and separately approve any actual restore.
2. Use the pinned release migrations, the same packaged Flyway 12.11.0 engine and the owner-only migration credential. Run controlled Flyway `migrate` through V10, with clean disabled and baseline-on-migrate false. On failure, stop and inventory successful versions and actual transaction outcome before proposing recovery. Verify all expected tables, columns, constraints, indexes, history and unchanged aggregate data baseline. Run `validate` and confirm zero pending migrations.
3. Approve a SQL-created `gjn_production_runtime` login with no admin membership, ownership, schema or database CREATE privileges, or table mutations. Grant only CONNECT and public schema USAGE initially. Verify effective grants including PUBLIC and inherited privileges. Grant targeted reads only if required for approved metadata validation. Keep its credential separate in the owner’s secret store. Test its identity and grants read-only before any separately approved Spring startup test.

## Render handoff and disposition

Use `SPRING_PROFILES_ACTIVE=production`, `DB_URL=jdbc:postgresql://<production-endpoint>/<database>?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory`, the verified restricted `DB_USERNAME` and its managed `DB_PASSWORD`. Render supplies `PORT`. Production forces Hibernate validation, disables startup Flyway, rejects mixed profiles and keeps the Hikari pool at four by default. Keep Gmail, Google Sign-In, JWT and OTP settings out of the health-only service. The current Blueprint and image default to staging, so set the production profile explicitly in a separately approved manual deployment.

The read-only phase stopped before migrations, role changes and startup. The subsequent owner approval and execution results are recorded below. See the [Neon guide](../05-deploy/neon-staging-and-migration-guide.md) and [Render guide](../05-deploy/render-deployment-guide.md).

## Verification and evidence

The offline Maven command `mvnw.cmd -o -B -ntp -Dtest=ProductionDatabaseEnvironmentTests,ProductionEndpointGateTest,StagingEndpointGateTest test` passed 12 cases in 26.346 seconds with zero failures, errors or skips. It used Temurin 25 and verified that repository source and build inputs matched the tested snapshot. Java 17 execution and Docker remain verified by the previous published [CI run](https://github.com/Khaire7031/Get-Job/actions/runs/46949667642). No runtime or deployment code changed in this milestone.

| Stakeholder acceptance | Evidence and disposition |
| --- | --- |
| Owner can reuse production without provisioning another environment | AC-01, AC-02, AC-03 and AC-15 passed within this operation. Exact branch mapping read, and no resource or branch mutations were made. |
| Database operator can identify the safe migration boundary | AC-04 and AC-05 passed. AC-06 awaits approval. AC-07 and AC-09 remain unexecuted. AC-08 is an expected pre-migration failure while V1–V10 are pending. |
| Security and QA can verify deployment restrictions | AC-10 is blocked on a restricted role. AC-11 passed for the client-to-endpoint connection. AC-13 and AC-14 passed for the offline route checks and sanitized inspection. |
| DevOps and reviewer can reproduce the handoff | AC-12, AC-16 and AC-17 passed for the documented handoff and evidence. Git publication, restricted-role startup and deployment remain pending. |

## Owner approval and recovery checkpoint

The owner approved V1–V10 on the exact production branch and database, the restricted runtime login and the recovery preflight. The owner also approved a production-profile startup check conditional on read-only runtime behavior and disabled email. Publication, Render service creation and any restore require separate approval.

Neon accepted the historical schema GET for the pre-change point at `2026-12-02T19:44:23Z` (3 December 2026, 01:14:23 IST) and returned the expected empty schema in 1.41 seconds. The six-hour history setting and historical schema response were checked again immediately before the approved operation. An initial GET with an inline query string failed. Using the CLI's explicit GET query flags corrected it. A local PowerShell debug-stream handling error stopped the first execution wrapper before SQL writes, and the corrected wrapper repeated the recovery gate. No restore or branch creation was used to verify recovery.

The verified point was subject to Neon's six-hour retention window. It provided a time-limited recovery option and did not create a permanent backup.

## Executed production changes and verification

| Check | Actual result |
| --- | --- |
| Migration | On the reverified target, Flyway 12.11.0 migrated V1–V10 in 63.316 seconds. Post-migration `validateWithResult` succeeded for 10 migrations and `info` reported 0 pending. |
| Catalog and data | Verified 11 application tables and the history table, 33 valid indexes including all 12 named migration indexes, 12 primary keys, 9 foreign keys, explicit constraints and the V9/V10 job columns. All 11 application tables were empty, consistent with the pre-migration baseline. |
| First role transaction | Role creation returned SQLSTATE `XX000`. Read-only follow-up confirmed the role was absent and all ten successful migration history rows remained. Neon documents that SQL role creation rejects client-generated SCRAM verifiers. |
| Role recovery | Created the exact least-privilege role with NOLOGIN and an initial secret. Neon provisioned the final secret while login remained disabled. Saved the final credential with Windows owner-bound encryption before enabling login. The successful role-only run took 29.47 seconds including control-plane pinning. Existing credentials were untouched. |
| Effective runtime privileges | Certificate-verified TLS connected to the pinned direct endpoint. The ordinary session defaulted to read-only. CONNECT and schema USAGE passed. Database and schema CREATE, table and column privileges, ownership, admin attributes and role memberships were absent. Database TEMP was inherited from PUBLIC and left unchanged. |
| Production startup | The existing release-17 JAR reached loopback readiness in 18.53 seconds on local Temurin 25 with `production`, the restricted role and no email or auth secrets. Hibernate schema validation succeeded without additional table grants. GET/HEAD health passed, an untrusted Origin was denied, and all 25 protected route cases returned 401. The local process was stopped. |

The runtime password remains outside the repository, encrypted for the authorized Windows account. The separate non-secret owner handoff file contains the exact direct JDBC URL, role and profile. See the [Render guide](../05-deploy/render-deployment-guide.md). The published Blueprint still selects staging, so the production override is required at service creation. No Render service, additional Neon project, branch or paid resource was created. Git publication remains pending separate approval.

The post-startup owner read-only audit confirmed all 11 application tables remained empty, all 10 successful history rows retained checksums, and 12 primary keys, 9 foreign keys, 8 unique and 28 check constraints were present with no invalid constraints. The workflow retrieved no personal data. AC-01 through AC-17 passed for Phase 1. Hosted service creation, workspace validation and live Render smoke tests belong to GJN-DEPLOY-BE-002-B.

The owner accepted all 17 Phase 1 criteria and approved publication of these eight documentation paths after security review. The publication scope covers documentation and evidence. The verified commit, push, remote parity and CI outcome are recorded in sanitized supporting evidence after GitHub acknowledges them.

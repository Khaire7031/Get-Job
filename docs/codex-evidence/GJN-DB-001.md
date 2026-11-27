# GJN-DB-001 — Neon PostgreSQL integration

Migrate Get Job Now from SQLite to Neon PostgreSQL 18 while preserving job data,
UUIDs, API responses and Gmail OAuth configuration.

## Phase 1 assessment

- Spring Boot 4.2.0 targets Java 17. Spring Data JPA and Hibernate use Xerial
  SQLite JDBC 3.50.3.0 and the Hibernate community SQLite dialect. The
  working-directory `getjobnow.db` is configured with `ddl-auto=update` and
  SQL logging enabled. The repository uses derived queries and UUID keys.
- Read-only SQLite inspection found one `job_posts` row and one 16-byte UUID
  BLOB. `PRAGMA quick_check` returned `ok`. The primary-key index was the only
  index, and the table had no foreign keys. Fields other than the primary key
  were nullable. No duplicate non-null URL groups, invalid JSON rows or values
  exceeding declared `varchar(255)` widths were found.
- Both timestamps are stored as integers. Before import, establish their
  expected wall-clock values through the existing SQLite application read path.
  The writer's JVM timezone is unverified. Posted-date text and application
  deadline are strings. The service serializes skills, hashtags and additional
  contacts as JSON strings, which the job endpoints return as strings.
- The automated suite currently has one context-load test that inherits the
  configured datasource. HTTP fixtures cover job create, list and retrieval
  and include a separate Gmail send request. Phase 1 ran no build or tests.
- Boot manages pgJDBC 42.7.14 and Flyway 12.11.0. PostgreSQL 18 is documented
  as supported by Flyway with its PostgreSQL module. Dependency resolution,
  schema validation and end-to-end compatibility still require verification.
  [Boot dependency definitions](https://raw.githubusercontent.com/spring-projects/spring-boot/v4.2.0/platform/spring-boot-dependencies/build.gradle) ·
  [Flyway supported versions](https://documentation.red-gate.com/flyway/getting-started-with-flyway/system-requirements/supported-databases-and-versions)

## Phase 2 CLI and discovery

| Check | Sanitized result |
| --- | --- |
| `Get-Command neon.cmd,neon.exe,npm.cmd,npx.cmd` | npm and npx available. No Neon executable found on PATH. |
| `npm.cmd i -g neon@latest` | Failed with `EPERM` creating the global npm directory. |
| `npm.cmd view neon@latest version` with a temporary cache and no retries | Sandboxed registry request failed with `EACCES`. |
| `npx.cmd --yes neon@latest --version` with a temporary npm cache and escalation | Succeeded and returned `9.10.0`. No global installation was needed. |
| `npx.cmd --offline --yes neon@latest … --help` | Reviewed the top-level commands and `login`, `init`, `link` and `deploy` options. Offline here applies to npm package resolution. |
| `npx.cmd --offline --yes neon@latest --no-analytics me --output json` | Authentication required. Account output was captured and suppressed. |

### Authenticated discovery

Neon CLI 9.10.0 reused the temporary npm cache. Discovery commands used
`npx.cmd --offline --yes neon@latest --no-analytics` and JSON output. Only
selected project and branch metadata was displayed.

| Command | Sanitized result |
| --- | --- |
| `login` | Browser sign-in completed and the CLI exited 0. |
| `me --output json` | Authentication verified. Identity details suppressed. |
| `orgs list --output json` | Found `org-wild-fog-37798839` on the Free plan. |
| `projects list --org-id org-wild-fog-37798839 --output json` | Found Get Job Now (`crimson-night-08574717`), PostgreSQL 18, AWS US East 2 (`aws-us-east-2`). |
| `branches list --project-id crimson-night-08574717 --output json` | Only `production` (`br-broad-pine-bec1uzvl`), ready and default. No development branch exists. |
| `branches create --help` | Confirmed `--parent`, `--name`, `--compute`, `--type`, and `--no-secrets`. |

Proposed command, pending separate approval:

```powershell
npx.cmd --yes neon@latest branches create --project-id crimson-night-08574717 --parent br-broad-pine-bec1uzvl --name development --compute --type read_write --no-secrets
```

This would create a development branch from a point-in-time copy of production
and add one read-write compute. Parent data present at branch creation would
be visible on the development branch. The second branch fits the published
Free limit of 10 branches per project. Compute usage counts toward the shared
100 CU-hours per project per month, and the project has 1 GB of database
storage. Actual remaining usage was not inspected. [Neon Free allowances](https://neon.com/blog/neon-free-plan-1-gb-per-project)

No local Neon skill was found in the workspace or the Codex skills directory.
Neon's published guidance favors branch-first work, browser sign-in for a human
account, and explicit branch targeting. Its pooling documentation recommends
direct connections for migrations. [Neon skill](https://neon.com/docs/ai/skills/neon/SKILL.md) ·
[Neon Postgres skill](https://github.com/neondatabase/agent-skills/tree/main/skills/neon-postgres) ·
[Connection pooling](https://neon.com/docs/connect/connection-pooling)

## Proposed initialization and environment configuration

CLI linking is optional because discovery commands take explicit IDs and Spring
uses its JDBC settings directly. If local linking is approved after branch
creation, the command is `neon link --org-id org-wild-fog-37798839 --project-id
crimson-night-08574717 --branch <verified-dev-branch> --no-env-pull --no-config`.
CLI 9.10.0 documents both skip flags. This writes local branch context to
`.neon`. Treat `/.neon` as checkout-local and add it to `.gitignore` if linking
is performed. Inspect its keys and report only whether secret-bearing fields
exist. No `.neon` was generated or inspected. `neon init -y` can install agent tooling, pull environment values into
`.env` or `.env.local`, and generate `neon.ts` with npm dependencies. The Java
application can use the existing Postgres service directly. `neon deploy` applies
the `neon.ts` policy to the selected branch, can provision declared services or
deploy functions, and can pull environment values. Existing Postgres alone does
not require a deploy. The approved decision is to skip both `init` and `deploy`.
Neither command was run. [Init](https://neon.com/docs/cli/init) ·
[Link](https://neon.com/docs/cli/link) · [Deploy](https://neon.com/docs/cli/deploy)

- Map `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` to Spring datasource URL,
  username and password. Convert the host and database from any Neon URI to a
  direct `jdbc:postgresql://` URL and keep credentials in their own variables.
  Use `sslmode=verify-full` with a configured trust source. The development
  endpoint is unavailable until the branch and read-write compute exist.
  Obtain the direct host and database name through Neon's connection dialog
  after creation, with pooling disabled. Use development-specific credentials.
- Reuse the root `.env` import, with process environment taking precedence.
  `.env.local` and resource-directory `.env` are outside this import. A
  Neon `DATABASE_URL` alone would not populate the three Spring settings.
  Preserve all Gmail settings. Store production credentials in the deployment
  environment and use separate development credentials locally.
- No environment file was edited or backed up during this phase. Before any
  operation that writes environment files, store the backup outside the checkout
  and build context in a user-restricted location. Keep connection URLs and
  credentials out of output and build artifacts.

## Approved design and pending verification

Use direct JDBC, certificate-verified TLS, HikariCP with four maximum connections
and zero minimum idle, Flyway and Hibernate `validate`. Preserve native UUIDs,
nullable fields and JSON text. Use PostgreSQL `text` where needed to preserve
input lengths. Enforce unique non-null post URLs and preserve HTTP 409 on
duplicates. Keep development and production separate.

Pending work includes inspection of the approved destination schema, an isolated
PostgreSQL 18 build and API test, a consistent SQLite backup, a transactional
import rehearsal, comparison of counts and fields, and a restart persistence
check. Preserve the one source record and its UUID. On import failure, roll back
the transaction. Retain SQLite for recovery and reconcile any post-cutover writes
before switching back. Destination counts and runtime compatibility remain
unverified. At the end of Phase 2, no app source, environment files, branch
resources or data had changed.

## Development branch and credentials

- Verified the Free plan and one existing branch before creation. The approved
  command created `development` (`br-rapid-resonance-be8w29w7`) from
  `br-broad-pine-bec1uzvl`. The branch was ready with read-write compute
  `ep-round-king-bea5o3mz`. Production still matched the previously verified
  ID, name, ready state and default-branch status. No production SQL was run.
- A first metadata comparison did not parse the multi-branch output correctly.
  Repeating the listing with a JSON parser verified both branches. No branch
  creation retry was made.
- The direct development endpoint was checked against the expected compute
  before connecting. PostgreSQL reported major version 18. A client connection
  using `verify-full` and the Java trust store succeeded in about 3.5 seconds.
  A first probe also required a positive backend SSL flag and failed that
  check. The retry checked JDBC client TLS via the pgJDBC connection mode.
- Read-only inspection found zero non-system tables before migration. A
  branch-only app login was created with database CONNECT and public schema
  USAGE and CREATE. Its connection and schema access were verified. The login
  can own the objects it creates through Flyway.
- The existing root environment was backed up before appending three
  development settings. Byte comparison confirmed that the entire previous
  content was preserved. The credential values and full connection URL are
  excluded from this report. No Gmail email was sent. CLI initialization,
  deployment, linking and automatic environment pulls were skipped.

## SQLite baseline and recovery

- Created a consistent snapshot with SQLite's online backup API using a
  read-only source. The first ACL command rejected an unprefixed Windows SID
  before writing backup files. Retrying with the numeric SID form established a
  single user access entry before backup.
- The restricted backup folder is under the current user's local app data,
  outside the repository, Maven resources and Docker context. The backup
  returned `ok` from `integrity_check`, with one row and one 16-byte UUID
  BLOB. The original SQLite SHA-256 was unchanged. Git ignored the original
  database, environment paths and a representative backup path.
- The packaged pre-change application ran on loopback against the backup in
  read-only mode with Hibernate schema validation. List and UUID lookup
  returned the one record and preserved JSON-string fields. Missing and
  malformed UUIDs returned HTTP 404 and 400. The original API's UUID and both
  timestamp values were saved in `sqlite-api-baseline.json` in the restricted
  backup folder. This establishes the reference values without inferring the
  writer's JVM timezone.
- The SQLite record and backup remain available for Phase 5. No import ran.

## PostgreSQL implementation and verification

- `pom.xml` uses centrally managed pgJDBC 42.7.14, Boot's Flyway starter and
  Flyway's PostgreSQL module 12.11.0. The packaged runtime contains Hibernate
  7.4.15.Final and HikariCP 7.1.0. SQLite JDBC and its community dialect were
  removed from the app runtime. A future standalone importer can open SQLite
  independently, as the backup inspection did with Node's built-in SQLite.
- `application.properties` maps three environment values and enables Flyway
  with clean disabled. Hibernate validates the schema. HikariCP uses a four
  connection maximum, zero minimum idle, 30-second acquisition timeout and
  15-second pgJDBC connection timeout. Routine SQL and JDBC URL banners were
  reduced after inspecting the private startup logs.
- `V1__initial_schema.sql` and `JobPost.java` use a UUID primary key, nullable
  text and local timestamps. PostgreSQL permits multiple null URLs under the
  named URL constraint. The service still performs the existing URL check and
  maps SQLSTATE 23505 for that specific constraint to the existing HTTP 409.
  PostgreSQL's B-tree index has a size limit for exceptionally large,
  incompressible URL values. Other text fields have no 255-character limit.
- `.\mvnw.cmd clean verify` passed with two database-free service tests.
  The available JDK 25 compiled with release 17. Maven warned about HTTP 401
  fetching optional repository prefix metadata and Mockito dynamic attachment.
  Docker was not available on PATH, so Testcontainers was not used.
- The packaged application started against `development` with Hibernate
  schema validation and Flyway V1. A subsequent JDBC check confirmed the V1
  success entry. The first startup was ready in about 35 seconds and the
  restart in about 25 seconds. HTTP smoke tests checked create, list, UUID
  retrieval, missing and malformed UUIDs, sequential and concurrent duplicate
  requests, long descriptions and URLs, JSON-string responses, two null URL
  inserts and persistence across restart. Four concurrent duplicate requests
  yielded one 201 and three 409s. Cleanup removed only the three fictional
  records. The development job count after cleanup was zero.
- Suspended only the development compute for a cold-start test and confirmed
  its `idle` state before launching the final JAR. The app resumed the compute
  and served an empty job list in about 31 seconds end to end with the approved
  pool and connection timeouts. The final successful startup log contained no
  complete PostgreSQL JDBC URL.
- With the final JAR, startup without local database settings and startup
  with an invalid process-level `DB_URL` each exited 1 with a datasource
  diagnostic. The second check ran alongside a valid root `.env`, confirming
  that the process value takes precedence. Initial PowerShell probe output did
  not classify the failure correctly. Reading the Java exit code and capturing
  output privately with the process API resolved the check.
- The JAR contained the intended migration and dependencies. A filename scan
  found zero environment, database, backup or credential entries. An exact
  match scan in packaged application entries found zero matches for the
  nonblank configured database password and Gmail settings. Docker
  exclusions were reviewed statically. `.env.example`, `.gitignore`,
  `.dockerignore` and `README.md` were updated for local configuration and
  backup handling. The automated service tests cover the URL constraint and
  propagation of other uniqueness failures.

Suggested commit message after human review

`feat(db): integrate Neon PostgreSQL with Flyway schema validation`

Phase 5 import and any production migration require separate approval. No
commit or push was made during this phase.

## Phase 5 — Development import

The approved source was the verified SQLite snapshot in the restricted local
backup folder. The original SQLite SHA-256 matched the earlier check before
and after import. The importer opened the snapshot read-only, reran
`integrity_check`, and verified the source column set, UUID bytes, count and
the private API baseline. The captured API wall-clock timestamps were used
directly as `LocalDateTime` values. The migration did not infer a JVM timezone
or recreate identifiers and timestamps.

The standalone PowerShell launcher and Java importer are in
`tools/sqlite-migration/`. They use the cached driver and JSON libraries
outside the Spring Boot runtime. The importer requires the approved direct
development compute host, development login, certificate and hostname
verification, PostgreSQL 18, Flyway V1, and the expected columns and
constraints. It serializes concurrent writes during import with a table lock,
inserts missing UUIDs explicitly, and compares text fields, SQL nulls, UUIDs,
and timestamps before committing. Existing rows are skipped only after an
exact comparison. A conflict aborts the transaction. Dry run uses a read-only
transaction and reports potential inserts and conflicts.

Executed from the repository root with `$snapshot` and `$baseline` pointing
to the private backup and baseline:

```powershell
$importer = '.\tools\sqlite-migration\Import-JobPosts.ps1'
& $importer -Mode DryRun -Backup $snapshot -Baseline $baseline
& $importer -Mode SelfTest
& $importer -Mode Import -Backup $snapshot -Baseline $baseline
& $importer -Mode Import -Backup $snapshot -Baseline $baseline
.\mvnw.cmd clean verify
```

| Run | SQLite rows | PostgreSQL before | Inserted | Identical UUIDs | PostgreSQL after |
| --- | ---: | ---: | ---: | ---: | ---: |
| Dry run | 1 | 0 | 0 (1 eligible) | 0 | 0 |
| Import | 1 | 0 | 1 | 0 | 1 |
| Import rerun | 1 | 1 | 0 | 1 | 1 |
| Final dry run | 1 | 1 | 0 (0 eligible) | 1 | 1 |

The rerun found zero unrelated rows. The existing row followed the skip path,
which executes no update. The transaction verified the same UUID, both
timestamps, and all 36 text columns, including JSON text, recruiter and
application fields, URL and status. No duplicate was introduced.

The automated standalone self-test used a session-local PostgreSQL temporary
table cloned from the development schema, with fictional data only. The
same-UUID and same-URL conflict cases each inserted a preceding row and then
rejected the conflict. Afterwards the preceding insert was absent, the seed
matched exactly, and the count was still one. The real destination table was
outside the failure tests.

## Final verification and security

- The final Maven build passed with two tests, zero failures, zero errors and
  zero skipped. The tests cover the expected URL-conflict classification and
  propagation of a different unique constraint error. The separate importer
  self-test supplements them without creating a live-database build dependency.
  The build compiled with release 17 on the available JDK 25. Maven generated
  optional repository metadata warnings, and SQLite JDBC emitted SLF4J and
  native-access warnings under JDK 25. The commands completed successfully.
- The development application validated the schema at startup, and Flyway
  history still showed V1 successful. Both list and UUID lookup returned all
  39 expected fields from the SQLite snapshot and original API baseline,
  including after restart and cleanup. Fictional requests reverified create,
  long strings, JSON-string fields, nullable URLs, UUID syntax and missing
  record responses, and sequential and concurrent duplicates. Concurrent
  requests yielded one 201 and three 409s. All three fictional rows were
  removed. A final count and API comparison confirmed the migrated row was
  the sole remaining job.
- Missing database configuration and a deliberately invalid process-level
  override each failed startup with exit 1 and a datasource diagnostic. The
  valid root environment file was in place for the override test.
- The import guard rejected an unapproved fictional host before opening a
  connection. Both final live API runs' captured startup logs had zero matches
  for the configured database password or full JDBC URL.
- Git ignored the root and resource environment paths, SQLite source and a
  representative backup path. No ignored paths were tracked, and the example
  contained placeholders only. Maven and Docker exclusion rules were reviewed.
  The final JAR contained no credential or backup paths and no exact matches
  for the nonblank configured secret values in packaged application entries.
- The working copies of tracked files, the Git index, and the two locally
  reachable commits were scanned for known credential signatures, sensitive
  paths, and exact nonblank local values. These scoped checks returned zero
  matches. The earlier OAuth exposure in GJN-SEC-001 remains a historical
  finding. Prior rotation and revocation could not be independently verified
  and remain human actions. No rotation, Gmail send, commit or push was made.
- A final Neon metadata listing showed development ready and production still
  ready and default with its original branch ID. All PostgreSQL connections
  were to development. Flyway clean remained disabled. Docker was still
  unavailable on PATH, so Docker image and Testcontainers verification are pending.

### Startup timing

Times are measured from process launch. The cold run followed verification
that the development compute was idle. The warm run reused that compute after
the first application exited.

| Milestone | Cold | Warm |
| --- | ---: | ---: |
| First Spring Boot application log | 2.09 s | 1.07 s |
| Hikari pool start → ready | 3.77 s | 3.11 s |
| Flyway validation logged | 15.83 s | 12.38 s |
| Flyway reported schema up to date | 21.27 s | 17.46 s |
| Hibernate persistence unit → entity manager factory ready | 6.00 s | 4.10 s |
| HTTP ready | 32.25 s | 26.36 s |

Hikari's interval combines connection establishment and any compute wake-up
delay. This run did not independently isolate those two costs. The startup
milestones also include local JVM and Spring initialization and other work
between the logged events. No pool settings or compute size changed for the
comparison. Two further starts reached HTTP in 26.50 s and 31.16 s, showing
variation even without a deliberate suspension. The first test harness hit
a Windows log-file sharing error after measuring readiness. API checks were
rerun with log inspection after exit.

## Human review and production prerequisites

- Review the sanitized development results, importer, README and existing
  schema before approving a production plan.
- Confirm old Gmail OAuth credentials were rotated and exposed refresh tokens
  revoked. Review exposure in remote refs and prior artifacts as applicable.
- Before production cutover, confirm the exact endpoint and distinct
  production credentials, inspect the target schema and Flyway history,
  confirm current source counts and freeze writes for a fresh consistent
  SQLite snapshot. Capture matching API baseline timestamps and UUIDs.
- The importer intentionally pins development. A production-target change,
  schema migration and import require separate review and approval. Verify
  TLS, the dry run, all fields and post-cutover counts before routing traffic.
- The importer rolls back its own transaction on failure. For a rollback
  after cutover, stop writes, preserve both data stores, and reconcile any
  PostgreSQL-only writes before returning traffic to SQLite. Retain the
  original file, backup and private baseline through the review.

Phase 5–8 repository changes are the two standalone importer files,
`README.md`, and this report. Suggested commit message after approval:
`feat(db): add transactional SQLite to PostgreSQL migration`.

## Development closure and final code review

Phases 1–8 are complete for development. The approved migration moved one
SQLite job into an empty development destination. The destination remained at
one after the idempotency rerun and test cleanup. The UUID, both timestamps and
all 39 API response fields were preserved. The temporary-table tests rejected
UUID and URL conflicts and rolled back the preceding inserts. The live
concurrency check returned one HTTP 201 and three HTTP 409 responses. The
measured cold and comparison warm startups took 32.25 s and 26.36 s.

The final `.\mvnw.cmd clean verify` succeeded in 28.166 s with two tests,
zero failures, zero errors and zero skips. It compiled for Java 17 using
JDK 25. Both tests use a mocked repository and launch no Spring context.
Database and Gmail process settings were removed for the build. No live
database test, application startup or Gmail send occurred during closure.
Docker and Testcontainers verification remain pending.

No critical finding was identified. The following high-priority items remain
open and were left unchanged under the read-only code review scope.

1. **Rollback failure.** In the importer, the unconditional
   `setAutoCommit(true)` in `finally` can attempt a commit if rollback itself
   throws, and the cleanup exceptions can mask the original error.
   Keep auto-commit disabled after an uncertain rollback, discard that
   connection, and preserve the first exception. The successful rollback
   tests above do not exercise a rollback failure.
2. **Snapshot and API baseline pairing.** The importer checks the UUID set and
   timestamp nullability, then takes wall-clock timestamps from the baseline.
   A baseline from a different snapshot with the same UUIDs and null pattern
   can pass. Bind the baseline to its exact snapshot at capture time, for
   example with a manifest containing both file hashes. The verified
   development run used the matched original snapshot and baseline.
3. **Production TLS and startup migration.** The importer enforces verified TLS
   on the pinned development endpoint. The Spring Boot runtime takes
   `DB_URL` as configured and runs Flyway on startup. Before production access,
   enforce verified TLS in runtime configuration and gate schema changes
   behind an explicitly approved migration step with reviewed privileges.

Additional review findings are the B-tree size limit for exceptionally large
incompressible post URLs, the absence of a bounded importer lock wait, and
the possibility of staging a copied private baseline outside an ignored
backup directory. Keep the actual baseline outside the checkout and use
explicit staging paths. The database-free Maven suite covers two exception
classification cases. Schema startup, concurrency and importer behavior are
covered by the recorded live or standalone checks. A default automated
PostgreSQL regression suite and rollback-failure simulation remain gaps.
No unnecessary runtime dependency, unrelated code change, hardcoded
credential or unclosed normal-path JDBC resource was identified.

Local Git fetch and push URLs match the intended GitHub repository. Review
covered the working changes, untracked importer files and both locally
reachable commits. The commit candidates had no exact configured-secret
matches, recognized credential signatures or full Neon JDBC endpoint. Git
excludes the checked environment, SQLite, backup-directory and log paths.
The actual private baseline and backups are outside the repository. This
scope cannot establish prior Google OAuth rotation or refresh-token
revocation. Confirm both before public deployment.

**Status** — The development result is accepted and verified, with code
review findings open. Production migration is intentionally deferred.
Human approval is required before code remediation, committing, pushing
or beginning any production work.

## Final Review Remediation

| Issue | Before | Remediation |
| --- | --- | --- |
| GJN-DB-FIX-001 | Auto-commit was restored unconditionally, even after a failed rollback. | Restore auto-commit only after a known successful completion. Preserve the original migration exception and attach cleanup errors. Discard the connection after rollback failure. Report commit failures as uncertain, discard the connection and require destination verification before a retry. |
| GJN-DB-FIX-002 | The API baseline matched UUIDs and timestamp nullability independently of the source snapshot bytes. | Require a version-1 baseline with a SHA-256 string. Verify the hash on a private working copy and open that exact copy read-only and immutable. Reject unsupported or missing manifests and mismatched snapshots before opening the destination. |
| GJN-DB-FIX-003 | The common Spring configuration loaded local `.env`, accepted the supplied JDBC URL and enabled startup Flyway. | The default development profile retains local configuration and Flyway. Production is explicit, requires environment-provided database settings, rejects non-verifying TLS and conflicting datasource or driver properties, disables startup Flyway, and enforces Hibernate schema validation and Flyway clean protection. |
| GJN-DB-FIX-004 | Importer table lock acquisition had no timeout. | Set a PostgreSQL transaction-local five-second lock wait for schema checks and importer operations. Report SQLSTATE 55P03 as a sanitized timeout and roll back the failed operation. |
| GJN-DB-FIX-005 | Very large values for the unique `post_url` index could exceed PostgreSQL's entry limit. | Keep the existing schema and API. A typical job permalink is small, but a very large incompressible URL may fail at the index and produces a database error rather than the named uniqueness conflict. Measure supported inputs and approve a defined byte-based validation policy and client error before changing the contract. [PostgreSQL B-tree limits](https://www.postgresql.org/docs/18/btree.html) |
| GJN-DB-FIX-006 | Default Maven tests covered exception mapping, and the importer self-test required development PostgreSQL. | Add independent Spring profile tests and a standalone isolated importer regression command. Preserve the two service tests and the optional development self-test. |

The historical private baseline was left intact. It was not upgraded or used
by the new importer. A new import requires recapturing a version-1 baseline
using the original application's read path against the exact consistent backup.
The README specifies the hash, JSON fields and safe timestamp capture.

### Verification

- `.\mvnw.cmd clean verify` passed in 19.622 seconds. Seven tests passed with
  zero failures, errors or skips. The five profile tests use a minimal Spring
  context without database auto-configuration. They cover the TLS URL and
  driver guards, missing deployment settings, profile exclusion, production
  Flyway gating and the development environment import and Gmail mapping.
- `.\tools\sqlite-migration\Import-JobPosts.ps1 -Mode RegressionTest` passed
  six transaction and lock cases and seven snapshot cases. It uses JDBC
  doubles for transaction behavior and fictional SQLite files for source
  binding. The timeout test verifies the SQL, simulated timeout and rollback
  sequence. No live contention or rollback failure was induced.
- An initial fixture run exposed SQLite's rejection of the PostgreSQL
  timestamp spelling. The fixture uses SQLite's timestamp spelling while
  retaining the shared column list. An initial profile test also caught
  an underscored environment-variable spelling that Spring's map binder
  did not enumerate. The final guard checks those keys directly as well.
- The original SQLite hash and original environment bytes still match.
  Scans found no sensitive paths or exact configured secret matches in
  packaged application entries. SQLite JDBC and private baseline files are
  excluded from the application JAR. All 14 commit candidates passed the
  scoped secret scan. Private baseline names are excluded from Git, Docker
  and Maven resources, and the real backup remains outside the checkout.
- The final JAR started under the default development profile with startup
  Flyway disabled for this check and Hikari connections set read-only. Job
  listing and UUID retrieval still matched all 39 fields for the single
  migrated job. The startup logs contained neither the JDBC URL nor the
  configured database password. Only GET endpoints were exercised.
- Git commit `d0716cb` remains intact. No files were staged, committed or
  pushed. No production access, production roles, migrations or Gmail sends
  were performed.

### Remaining work and review

- The production runtime and separate schema migration design are ready for
  review. Before any deployment, confirm the exact endpoint and trust store,
  provision distinct runtime and migration roles, approve the schema job,
  and verify its Flyway history. Data migration requires separate approval,
  a fresh consistent snapshot, a bound baseline and a rollback plan.
- PostgreSQL-backed automated integration tests, Docker and Testcontainers
  verification remain pending. The URL index limitation remains open pending
  API and schema approval. Prior Google OAuth rotation and revocation still
  require human confirmation.
- Review the importer and standalone regression test in
  `tools/sqlite-migration/`, the production guard, profile resources and
  Spring tests in `src/`, the Git/Docker/Maven private baseline exclusions,
  and the updated README and evidence. Keep the private source data and
  credentials outside the commit.

### Private importer role configuration

The pre-commit scan found the actual development login in the importer
destination guard. The approved remediation moved the expected role to
`MIGRATION_EXPECTED_DB_ROLE` in the private local environment and added a
placeholder to `.env.example`. Before connecting, the importer compares the
connection username against that independent setting. Before opening a
migration write transaction, it checks the active and authenticated
PostgreSQL roles against the expected role. The pinned endpoint, verified
TLS and existing schema checks remain in effect.

The local environment was backed up in the restricted backup location
before adding the setting. A byte comparison verified that existing database
and Gmail settings were preserved. Maven verification passed all seven tests
in 24.218 seconds. The standalone suite passed all 20 checks, including
seven destination checks. The Neon development self-test connected through
the destination guard and used only a session-local temporary table.

The repeated scan found no configured usernames, credential signatures,
private baseline files or migrated record identifiers in the proposed changes.
It also identified an existing record ID in two previously tracked HTTP
fixtures. These fixtures are outside the commit scope, and the value is
omitted here. The existing integration commit remains intact. Public push
remains gated on explicit confirmation of prior Google OAuth rotation and
refresh-token revocation.

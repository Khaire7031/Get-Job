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

# GJN-AUTH-005 — Google Sign-In and secure account linking

## Recovery and scope

The published checkpoint is `78198f76f9044f6b2c55f8b86ad3063a01e455b3` on
`main`. The first implementation session ended at the Codex usage limit
after the main code, fixtures, setup guide and initial tests were written.
The 216-test offline run before interruption passed and measured 89.29%
overall branch coverage. Three additional endpoint tests were present but
awaiting verification when work resumed on 1 December 2026. Recovery
reviewed the preserved changes and the empty Git index before running the
focused suite and the full regression.

## Implementation and security

- **Credential validation.** Google Identity Services supplies a popup
  callback credential. The application reuses Spring Security's Nimbus JOSE
  dependency and pins RS256 and Google's HTTPS JWK endpoint with bounded
  connection and read timeouts. It checks the issuer, sole audience,
  authorized party when supplied, expiration, issuance time, nonce, subject,
  email syntax and Boolean verified-email claim. Verification failures
  are generic and raw credentials are kept out of logs and persistence.
  Recovery found that Spring MVC debug logging could print parsed JSON.
  Google request and nonce response objects now redact their log
  representations. The regression test captures the MVC debug log.
- **Browser proof.** Login and link attempts use separate Secure, HttpOnly,
  SameSite=Strict cookies and expiring nonces. Linking also binds the proof
  to the current account. The API enforces same-origin HTTPS and Spring
  Security's cookie-backed CSRF proof. The initial linking test exposed a
  failing bearer-plus-CSRF flow. CSRF enforcement moved into the shared
  security filter before bearer authentication. Persistent counters limit
  requests, mailbox sends and linking attempts.
- **Account creation.** Verified Gmail or Google Workspace addresses can
  activate a new candidate directly. Other addresses require a fresh
  mailbox OTP before creation or linking. The OTP is bound to the verified
  subject, email and browser attempt. New Google accounts have a UUID,
  normalized email, validated name, verification timestamp and null
  password hash. An invalid or missing name prevents new account creation.
- **Pending account protection.** Conversion clears the pending password
  and registration binding, invalidates the open registration OTP and
  activates the passwordless candidate in one transaction with the identity
  and session. A concurrently activated password account stays protected
  by the active-account collision rule.
- **Returning login and linking.** Returning login uses the provider
  subject and current candidate status. Google email and name changes
  leave the local data intact. Active password accounts require a live
  application bearer session, a fresh link attempt, the matching verified
  address and password reauthentication. Uniqueness constraints prevent
  cross-account transfers and a second Google identity for the same user.
- **Session and schema reuse.** Login issues the normal JWT and refresh
  cookie with the existing 15-minute access, seven-day absolute and
  24-hour idle limits, rotation, replay revocation and logout. V6 adds
  `google_auth_attempts` with digests, expiry and bounded OTP guesses.
  The identity table and constraints come from V2. Published migrations
  V1–V5 and Maven dependencies are unchanged.
- **Configuration and fixtures.** `GOOGLE_SIGN_IN_ENABLED` defaults to
  false. A dedicated `GOOGLE_SIGN_IN_CLIENT_ID` is required when all
  development authentication flags are active. The production gate
  remains closed. The setup guide covers Cloud branding, audience,
  origins, trusted local HTTPS, the browser contract and separation from
  Gmail sender configuration. The REST fixtures contain placeholders.

## Verification

- [x] Focused authentication suite passed 86 tests. The complete
  `./mvnw.cmd clean verify -o` run passed **220 tests**, including those
  86 authentication tests, with zero failures, errors or skips. The
  published 200-test baseline remains in the suite.
- [x] The SQLite importer passed **20 checks** with six transaction and
  locking cases, seven snapshot cases and seven destination cases. The
  script ran under a process-scoped PowerShell execution policy with an
  explicit environment file path.
- [x] JaCoCo measured **96.08% line and 90.29% branch** overall
  (1323/1377 lines and 632/700 branches). Authentication measured
  **96.62% line and 90.21% branch** (800/828 lines and 350/388 branches).
- [x] Maven compiled application and test code with release 17 using
  Temurin 25.0.4.1. The executable Spring Boot JAR contained the expected
  launcher, application and Google classes, and Flyway V1–V6. Sampled
  application and Google entry classes had major version 61. Archive entry
  checks found no local environment files, SQLite databases or API test
  fixtures. A Java 17 runtime launch was outside this verification.
- [x] Git whitespace checks passed for the tracked changes and new files.
  The index stayed empty and `main` matched the local `origin/main`
  reference.
- [ ] PostgreSQL locking and migration execution await a disposable
  database run. Four new integration scenarios compiled with the test code
  and were outside the default offline suite. No Neon or live Google and
  Gmail operations were performed.

## Owner acceptance

1. Create and configure a development Google Auth Platform web client and
   add the exact local HTTPS origin. Enter the client ID in the development
   configuration and enable the Google flag alongside registration and JWT.
   [Setup and browser contract](../setup/google-sign-in-setup.md)
2. Run the prepared PostgreSQL scenarios on an approved disposable
   instance. The added scenarios cover pending-account conversion,
   linking and ownership, concurrent identity creation and nonce spending,
   and third-party mailbox proof. Current offline account and attempt tests
   use mocked JDBC. [PostgreSQL integration runbook](../testing/authentication-integration-test-plan.md#local-postgresql-setup-and-run)
3. After approval, exercise the GIS popup with the intended browser and
   test Gmail, Workspace and third-party addresses. Confirm a Google-only
   account can sign in, a password account can link, and refresh and logout
   work after a Google sign-in. Live Google and email delivery are pending.
   GJN-INT-001 Phase 3 browser and Gmail acceptance remains pending.

## File inventory

| Area | Added | Updated |
| --- | --- | --- |
| Backend (`src/main/java/com/pdk/job/auth`) | `config/GoogleSignInEnabled.java`, `controller/GoogleAuthController.java`, `service/GoogleAccounts.java`, `service/GoogleAttempts.java`, `service/GoogleCredentials.java` | `config/ApiSecurityConfig.java`, `controller/TokenController.java`, `dto/RegistrationRequest.java`, `service/AuthRateLimiter.java`, `service/RefreshSessions.java` |
| Configuration and database | `src/main/resources/db/migration/V6__create_google_auth_attempts.sql` | `.env.example`, `src/main/resources/application-development.properties` |
| Tests (`src/test/java/com/pdk/job/auth`) | `config/GoogleSecurityTest.java`, `service/GoogleAccountsTest.java`, `service/GoogleAttemptsTest.java`, `service/GoogleCredentialsTest.java` | `config/ProductionEndpointGateTest.java`, `config/TokenSecurityTest.java`, `service/AuthPostgresIT.java` |
| REST fixtures and docs | `api-tests/auth/google-sign-in.http`, `api-tests/auth/google-link.http`, `docs/setup/google-sign-in-setup.md`, this evidence file | `README.md`, `api-tests/README.md`, `api-tests/auth/negative-tests.http`, `docs/03-design/authentication-architecture.md`, `docs/03-design/authentication-database-design.md` |

## PostgreSQL verification follow-up

The authenticated Neon CLI confirmed project `crimson-night-08574717`,
branch `auth-integration-test` (`br-crimson-art-be1p218h`), and the
dedicated `gjn_auth_it` role. A private connection string matched the
pinned direct endpoint and `gjn_auth_integration` database. A read-only
JDBC connection used hostname and certificate verification and queried
the current database, role, backend TLS indicator and isolation marker.
The query completed, but the combined predicate did not establish the
required isolation proof. It did not identify which condition prevented
approval. The run stopped before executing any test or creating a schema.
PostgreSQL scenario counts were **0 executed, 0 passed, 0 failed and 0
skipped by the runner**. All 14 prepared scenarios remain unexecuted in
this follow-up. The existing branch and database were preserved, and
process-local credential variables were cleared.

The added V5-to-V6 scenario seeds a job, users and a Google identity,
asserts that only V6 is applied, verifies data and the attempt expiry index,
and tests both identity uniqueness constraints and the user foreign key.
The existing 120-second V1 upgrade deadline remains in place. The four
Google scenarios retain their assertions for concurrency, replay,
rollback, account ownership, pending conversion and third-party proof.
Migration execution and data preservation still require a successful
PostgreSQL run.

The security review found that legacy auth endpoints accepted raw JSON
as controller arguments, which could expose a password or OTP in MVC
debug output when enabled. The shared redacted `AuthRequestBody` now
protects Google, password login, registration, resend and verification
request bodies. DEBUG capture tests cover Google credentials, linking and
registration passwords, and registration OTPs. Issued challenges, session
grants and token responses use redacted representations. The configured
MVC logging levels and generic error responses remain in effect. Keep
request-detail logging and credential-bearing header capture disabled.

The follow-up offline run passed **221 tests**, including **87
authentication tests**, with zero failures, errors or skips. The importer
passed all 20 checks. JaCoCo reported 96.08% line and 90.29% branch overall,
and 96.62% line and 90.21% branch for authentication. Temurin 25.0.4.1
compiled with release 17. The repackaged Boot JAR contains V1–V6 and the
Google auth classes. The application and Google controller classfiles are
major version 61. Archive checks found no environment files, SQLite
databases or API fixtures. Git whitespace checks passed and the index
remained empty.

GJN-INT-001 Phase 3, the GIS browser flow and live OTP delivery remain
pending. [Integration runbook](../testing/authentication-integration-test-plan.md)

## Read-only isolation diagnosis

The prior scratch preflight was removed after its run. Its recorded predicate
required a database and role match, a single marker row, and a true
`pg_stat_ssl.ssl` value for the current backend. GJN-INT-001 used verified
JDBC TLS, the database and role, and a marker supplied to the fixture process.
It had no backend TLS metadata predicate and retained no marker value in the
published evidence. The fixture still requires a caller-supplied marker.
Repository history, provisioning evidence, the integration runbook and the
current process configuration supplied no independently established UUID.

| Check | Result |
| --- | --- |
| Neon project `crimson-night-08574717` | PASS |
| Disposable branch `br-crimson-art-be1p218h` | PASS |
| Pinned direct endpoint | PASS |
| Expected database in branch-scoped connection metadata | PASS |
| `current_database()` equals `gjn_auth_integration` | PASS |
| Expected role in branch-scoped connection metadata | PASS |
| `current_user` equals `gjn_auth_it` | PASS |
| `session_user` equals `gjn_auth_it` | PASS |
| JDBC certificate and hostname verification | PASS with `sslmode=verify-full` |
| Current backend `pg_stat_ssl.ssl` | FAIL. The row exists and the non-null value is false. |
| Marker table and row existence | PASS. Exactly one row exists. |
| Independently expected marker value match | UNAVAILABLE. No trusted expected value recovered. |
| Exclusion of development and production | PASS. The CLI confirmed distinct branch IDs and supplied connection metadata only for the disposable branch, whose host matched the historically verified pin. |

No connection, SQL permission, missing-row or null-value error occurred.
The false backend TLS flag explains the earlier rejection on this repeat
probe even though client certificate verification passed. The provider's
internal transport for this backend was outside the observed evidence.
The marker row count establishes existence. A value from that row was
neither selected nor used as independent proof.

The combined scratch diagnostic was replaced by one read-only probe that
reported each condition individually. The production application and
`DisposablePostgres` fixture were left intact. All 14 PostgreSQL scenarios
remain pending, with zero executed. No schemas, rows, migrations or branch
configuration were changed. The scratch probe and process-local password
were removed. This read-only diagnosis changed documentation only, so the
last offline result remains 221 Maven tests, 87 authentication tests and
20 importer checks. The full suite was not repeated.

Resume only after the owner can supply the original independently recorded
marker through private process configuration and the backend TLS requirement
can be verified on the approved endpoint. The current run did not authorize
changing that requirement or any Neon setting.

### TLS policy and marker proposal for owner review

Authenticated CLI metadata reconfirmed the project, disposable branch,
both excluded branch IDs, and the pinned direct endpoint, database and role.
This follow-up used the control plane only. Neon documents distinct
client-to-proxy and proxy-to-compute connections. Backend `pg_stat_ssl`
reports the connection visible to PostgreSQL and cannot verify the client's
TLS handshake. The observed false value is consistent with Neon proxying.
Neon's public documentation does not specify the expected flag or internal
encryption for this specific deployment. [Neon proxy](https://neon.com/docs/reference/glossary#neon-proxy) ·
[Neon connection errors](https://neon.com/docs/connect/connection-errors#couldnt-connect-to-compute-node) ·
[PostgreSQL statistics](https://www.postgresql.org/docs/current/monitoring-stats.html#MONITORING-PG-STAT-SSL-VIEW)

The proposal keeps certificate and hostname verification, authenticated
control-plane mapping, the exact endpoint pin and exclusions, SQL database
and role checks, and the independent marker as mandatory. The backend flag
would become diagnostic only for this pinned Neon target. PostgreSQL targets
that terminate client TLS directly retain the backend check. If the owner
requires backend TLS evidence for this run, the alternative is an approved
disposable PostgreSQL server with server-side TLS.

Owner approval is required separately for implementing the policy and
rotating only the existing marker row. The proposed marker file is
`%LOCALAPPDATA%\GetJobNow\auth-integration\neon-marker.uuid`. The runbook
contains the ACL, UUID generation, transactional rotation and independent
verification procedure, plus the focused regression test specification.
No policy code, marker, fixture or database state changed. All 14
PostgreSQL scenarios remain pending and the offline baseline is unchanged.
[Policy and test cases](../testing/authentication-integration-test-plan.md#approved-neon-policy-and-marker-rotation)

### Approved policy implementation and marker rotation

The owner approved the pinned Neon policy and one rotation. The
authenticated Windows launcher verifies the project and branch mapping,
the excluded branch IDs, and the pinned direct hostname, database and
role before opening a JDBC connection. The controller code and published
migrations were outside this change. Neon client TLS uses pgJDBC
`verify-full` and the existing Java trust store. SQL verifies the
database, current user, session user and exact private marker match.
The backend TLS flag is diagnostic for this approved Neon route only.
It remained false on both the rotation and the verification connection.
No claim is made about Neon's internal encryption.

The launcher created the UUID in the restricted private Windows file
documented in the runbook. The ACL owner and permitted identities were
checked before use. The transaction locked the existing marker table,
confirmed the single row, updated exactly that row and verified its
independently stored value before commit. A fresh certificate-verified
connection independently matched the stored UUID. No marker value was
printed or copied into evidence. The private file was preserved for future
runs.

The focused suite passed all **10 tests**, including live loopback pgJDBC
negative checks for untrusted certificates and hostname mismatch. The
first fixture run reported a Windows TCP abort on the server side after
certificate rejection. Handling that peer abort preserved the pgJDBC
failure assertions, and the full focused rerun passed.

The authenticated launcher then passed the mandatory metadata, endpoint,
ACL, JDBC certificate and hostname, database, both roles, and independent
marker checks. The read-only backend TLS diagnostic again returned false.
On PostgreSQL 18.7 the complete `AuthPostgresIT` run executed **14 scenarios**.
All 14 passed, with zero failures, errors or skips. No PostgreSQL rerun or
timeout change was required. The fresh V1–V6 and populated V1–V6 paths
passed. The populated V5 upgrade applied only V6, preserved the seeded job,
user and identity, and passed the expiry index and identity constraint
checks. Registration and OTP concurrency, refresh replay revocation,
logout, expiry, rollback, and all four Google scenarios passed.

The fixture cleaned its generated schemas and closed its pools. The launcher
cleared the test environment variables. The disposable branch and the
ACL-protected marker file remain available. Browser and live Gmail
acceptance are still pending.

The final offline build passed **231 Maven tests**, including **97
authentication tests**, with zero failures, errors or skips. The importer
passed all 20 checks. JaCoCo remained at **96.08% line and 90.29% branch**
overall and **96.62% line and 90.21% branch** for authentication. Temurin
25.0.4.1 compiled with release 17. The repackaged Boot JAR contains the
Google auth classes and Flyway V1–V6. Sampled application classes had major
version 61. The archive and Git file list contain no private marker file.
Git whitespace checks passed. The index is empty.

## Acceptance and deployment status

Live Google Sign-In acceptance and Google Cloud web client configuration
remain pending. GJN-INT-001 Phase 3 browser acceptance and live Gmail OTP
acceptance also remain pending. Production branch protection and deployment
are separate owner actions and remain pending. The offline and disposable
PostgreSQL results establish the test baseline for those steps.

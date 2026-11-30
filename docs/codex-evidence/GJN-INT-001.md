# GJN-INT-001 — Authentication integration preparation

## Repository review

Reviewed the AUTH-001 through AUTH-004 evidence, V1–V5 migrations, JPA user
persistence, transaction boundaries, browser-bound OTP registration, resend
and activation, JWT signature and claim checks, rotating refresh families,
logout, Spring Security filter chains, CSRF, cookie configuration, Gmail
delivery and REST Client fixtures. The worktree already contained staged and
unstaged authentication changes. Preparation did not stage files or alter
application source, migrations, previous evidence or credentials.

Observed from source and existing offline coverage:

- Registration pairs a six-digit code with the original Secure HttpOnly
  Strict browser cookie and an account-bound digest. A new browser is allowed
  to replace a pending attempt only within cooldown and issuance limits.
  Activation consumes the challenge under the user lock and preserves the
  Argon2id hash. Resend rotates proof within that binding. AUTH-004 leaves this
  path independent of JWT issuance.
- Login uses Argon2id and persistent IP/address counters. JWT validation pins
  HS256 and requires issuer, audience, timestamps and UUID identifiers. A
  protected request reads current account and family state. Refresh takes the
  family lock, re-reads the token, and returns a normal empty result after
  committing replay revocation. Logout revokes the recognized family.
- Auth and refresh cookies are host-only with Secure, HttpOnly and Strict
  settings. Login, refresh and logout use the same-origin CSRF bootstrap.
  Production exposes only health in the current filter policy. Verification
  email is queued after commit through a bounded in-memory executor and
  existing Gmail factory. Its live switch defaults off.

## Findings and blockers

| Severity | Finding and implication |
| --- | --- |
| High | No usable local PostgreSQL or container runtime was found. Neither real migration nor concurrent transaction behavior is established. The suite requires an approved disposable database. Neon branch identity is unconfirmed. |
| High before release | Current access rejects disabled users, but an eventual account-management flow must explicitly revoke families when disabling an account. Re-enabling without revocation could make a previously unrevoked family usable again. There is no account-management workflow in this milestone. |
| Medium | HTTPS behind a reverse proxy needs trusted forwarded-scheme handling. An incorrect scheme can make same-origin requests look cross-origin and fail the CORS policy. The local plan binds both processes to loopback and configures Spring forwarded headers. |
| Medium | Concurrent refresh can revoke the winning descendant when the second request observes the spent parent. This is the intended replay policy. Manual acceptance needs isolated jars and a client refresh single-flight policy. |
| Medium | Pending attempt replacement and per-address/IP limits can delay legitimate recovery. Test this in a disposable environment with fresh fictional addresses and verify the production ingress IP model before wider use. |
| Medium | Gmail queue acceptance does not prove delivery. A process restart, saturated executor or stale OAuth grant can lose a message. Recovery is resend after cooldown. No live OTP or provider acceptance was tested. |
| Low | REST Client behavior depends on its cookie jar, hostname and certificate trust. The loopback harness avoids manual handling of bearer and CSRF values. Its browser/TLS behavior is unverified. |

## Prepared artifacts

- `auth-postgres-integration` Maven profile and nine `AuthPostgresIT` scenarios.
  They use actual Flyway migrations, Hibernate/JPA and service transactions,
  deterministic time and capture-only email. The fixture accepts only loopback
  and checks the fixed disposable database, role and marker before DDL. It
  isolates fresh and upgrade cases in UUID-named schemas.
- Loopback Caddy config, a browser harness excluded from the application JAR,
  and a status-only local PowerShell session acceptance script.
- Local and Neon strategies, secure TLS and credential setup, Gmail acceptance,
  migration and end-to-end execution sequence, and exact approval and cleanup
  checkpoints. [Integration test plan](../testing/authentication-integration-test-plan.md)

## Verification

| Check | Actual result |
| --- | --- |
| Maven clean verify offline | 200 tests passed, including 66 authentication tests. Zero failures, errors or skips. |
| SQLite importer regression | All 20 checks passed. |
| JaCoCo overall | 95.83% line (1104/1152), 90.48% branch (523/578). |
| JaCoCo authentication | 96.35% line (581/603), 90.60% branch (241/266). |
| Java | Temurin 25.0.4.1 runtime, main and test compilation at Java release 17. |
| Packaged JAR | V1–V5 present. Integration test classes, tools, application preview, REST fixtures, private PDFs and environment file excluded. |
| Static checks | Browser JavaScript and PowerShell syntax passed. Git tracked, staged and new-file whitespace checks passed. |

The PostgreSQL tests were compiled and excluded from the default test run.
No prepared PostgreSQL test, Caddy deployment, browser acceptance, PowerShell
session acceptance or live provider operation was executed. Caddy and
PowerShell 7 were unavailable. No remote environment or trust store was
changed. Package and source review covered preparation only.

## Approval required

Approve a disposable local PostgreSQL provision and run, or confirm the exact
Neon project and nonproduction development parent before any cloud action.
Approve each remote migration and eventual deletion separately. Approve the
local TLS certificate trust installation and browser/session acceptance. Live
OTP delivery and any OAuth renewal require separate explicit approval for
the owner-controlled address and disposable backend. Google Sign-In remains
outside this milestone.

## Phase 2 execution status (30 November 2026)

The owner identified project `crimson-night-08574717`, expected development
parent `br-rapid-resonance-be8w29w7`, excluded production
`br-broad-pine-bec1uzvl`, and proposed child `auth-integration-test`. These are
owner-supplied identifiers. The control-plane preflight could not verify them.
No authenticated Neon CLI or API key was available. The browser access host
was unavailable, and the Windows browser fallback stopped when it could not
reliably identify the URL. Existing datasource settings were inspected by
key name only and were not used for a connection.

Project limits, cost headroom and development data sensitivity remain
unverified. Full-data branching is unsuitable without that confirmation.
The separately verified schema-only branch and dedicated database strategy
remains the proposed path. No branch, role, database, marker or credential was
created. No migration, concurrency run, browser acceptance or OTP delivery
occurred. PostgreSQL execution count is zero. All nine scenarios remain
pending. The current suite still enforces loopback-only isolation.

The independent offline rerun passed 200 Maven tests including 66 auth tests
with zero failures, errors or skips, and all 20 importer checks. Overall
coverage was 95.83% line and 90.48% branch. Auth coverage was 96.35% line and
90.60% branch. The build used Temurin 25.0.4.1 and Java release 17. The packaged
JAR and Git whitespace checks passed. These are ordinary regression results.

Resume with a private project-scoped control-plane credential. Verify the
exact project and branch identities, quota and data isolation before any
write. Keep the child if later created. Deletion requires separate approval.

## Phase 2 resumed with the authenticated Neon profile

The existing CLI profile verified Get Job Now (crimson-night-08574717),
development (br-rapid-resonance-be8w29w7), and production
(br-broad-pine-bec1uzvl). The organization reported Free, with two existing
branches and 3,758 project compute seconds used before provisioning. The
production branch did not have Neon’s Protected flag and remained excluded.
Development records were treated as potentially sensitive and were not read
or copied. Schema-only creation used the verified development source.
Neon recorded the disposable independent root auth-integration-test
(br-crimson-art-be1p218h) with init_source parent-schema. Its direct
read-write compute ep-wispy-lake-be5tqix0 was independently verified against
the branch and distinct from the development and production computes.

The branch-only test role owns the fresh gjn_auth_integration database.
The fixture pins its endpoint and verifies the TLS certificate via the
unchanged Java trust store. The database name, current role and marker gate
schema creation and cleanup. Credentials were confined to the test process,
with no credential file or repository environment change. Fictional
fixtures and capture-only delivery were used.

Initial setup attempts found a transient PostgreSQL transport reset
(SQLSTATE 08006) during V2, followed by a fixture schema-selection error
after successful V1–V5 migration. The migration files and application
behavior were preserved. The fixture now sets the schema explicitly on
each pooled connection after authentication. A subsequent nine-scenario run
passed eight cases. The V1 upgrade applied V2–V5 but timed out during the
end of the scenario at its 60-second fixture deadline. The focused rerun
uses a 120-second deadline with the same assertions.

### Live PostgreSQL results

| Run | Reported results |
| --- | --- |
| Full opt-in suite, after connection schema fix | 9 scenarios, 8 passed, 0 assertion failures, 1 timeout error, 0 skipped. |
| Focused V1 upgrade retry | 1 scenario, 1 passed, 0 failures, errors or skips. |
| Unique scenarios verified | All 9 observed passing across these two runs. |

On PostgreSQL 18.7, a fresh schema applied V1–V5 and validated with
Hibernate. The focused upgrade applied V1, inserted the fictional job,
then applied V2–V5. Flyway validation and preservation of that row passed.
Concurrent registration produced one normalized candidate with its original
attempt binding. Concurrent verification produced one activation,
persisted the failed attempt and preserved the Argon2id hash. Concurrent
resend created one replacement within the tested cooldown window.
Concurrent refresh created one descendant and a replay revoked the family.
A separate assertion confirmed revocation persisted after the HTTP 401.
Logout, independent session isolation, expiry, refresh rollback and
registration/activation rollback assertions also passed.

The disposable branch remains available. The suite cleans its generated
fixture schemas and leaves the dedicated database and marker. Browser
acceptance will require a separately authorized application schema setup
and deployment on the disposable branch. No browser or Gmail acceptance
was attempted. No subscription upgrade, environment file modification,
trust-store change, Git staging, commit or push occurred.

### Offline checks after live execution

Maven clean verify passed 200 tests including 66 auth tests, with zero
failures, errors or skips. The importer passed all 20 regression checks.
JaCoCo for this offline run was 95.83% line and 90.48% branch overall,
and 96.35% line and 90.60% branch for auth. These percentages are separate
from the live PostgreSQL outcomes. Temurin 25.0.4.1 compiled for Java 17.
The packaged JAR contained V1–V5 and excluded fixtures and integration
support. Git whitespace checks passed.

## Phase 3 preflight and approval checkpoint (30 November 2026)

The authenticated CLI reconfirmed the schema-only disposable branch
`br-crimson-art-be1p218h` and its distinct direct endpoint. A read-only
certificate-verified JDBC connection checked `gjn_auth_integration`,
the authenticated `gjn_auth_it` role, and the existing marker. No application
migration, registration or database write ran in Phase 3.

The sender setting matches the approved platform mailbox. The three existing
Google OAuth settings are populated. Values were not displayed and credentials
were not exercised. No recipient has been confirmed and no live OTP was sent.

The official portable Caddy archive was checked against its release digest.
A temporary localhost certificate and CA were generated without trust-store
changes. The temporary CA signing key was removed after issuance. The existing
harness returned HTTP 200 through Caddy on loopback over HTTPS with hostname
and chain verification using a process-local CA. The smoke check was HTTP
client verification only. Browser cookies, CSRF, activation, original password,
JWT, replay and logout acceptance were not exercised in Phase 3. Caddy was
stopped and no backend process was started.

Offline Maven passed 200 tests including 66 auth tests with zero failures,
errors or skips. The importer passed all 20 checks. JaCoCo was 95.83% line
and 90.48% branch overall, and 96.35% line and 90.60% branch for auth.
Temurin 25.0.4.1 compiled at Java release 17. JAR and whitespace checks passed.

Production's Neon Protected flag remains off. Recommend an owner-approved
protection change when supported by the plan, with an explicit cost review
before any upgrade. Keep production excluded by immutable ID and direct
endpoint in the meantime. No production settings changed.

Browser execution awaits approval for the specific current-user CA import.
Live OTP delivery additionally awaits the exact recipient. The next milestone
is to complete those controlled checks before considering GJN-AUTH-005.

### Phase 3 execution checkpoint

The owner approved the specific current-user CA import. An independent check
matched the SHA-256 fingerprint of both the public certificate and the
original local CA. The certificate identity is CN=Get Job Now Phase 3 Local CA,
thumbprint 83C1BA09388D45CE21CF8E6073A41C03CE33157D. OpenSSL validated the
localhost leaf and hostname against the CA. The CA signing key is absent.
The remaining localhost key inherits access limited to the sandbox account.

The supplied recipient was the literal placeholder YOUR_EMAIL_ADDRESS.
The trust import and temporary services were deferred to avoid leaving a
trusted certificate or live-delivery backend active while waiting for a
recipient. The current-user root did not contain the temporary certificate
at the checkpoint. No trust change, live mail, account activation or session
acceptance occurred on this attempt.

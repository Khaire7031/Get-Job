# GJN-AUTH-007 | Password recovery evidence

Verified offline on 1 December 2026 against main at the
5ae3f47538b71d2dbf2fd094017a8db0aa8afc3b checkpoint.

## Implementation

- Four development-only JSON endpoints implement request, resend, OTP
  verification, and password reset. The existing JWT security chain
  provides CSRF and same-origin protection.
- The request and resend response is independent of account eligibility
  and delivery. Persistent request counters run before bounded scheduling.
  Eligibility and the rolling delivery window are checked in a transaction.
  Gmail delivery runs after commit through the existing email executor.
- The browser cookie contains 256 bits of entropy. PostgreSQL stores keyed
  digests of the browser binding, purpose-separated OTP, and opaque
  authorization. Reset proof is single-use and bound to the same browser.
- The transaction validates eligibility and the authorization, writes the
  Argon2id credential, consumes recovery state, and revokes refresh sessions
  and tokens. Existing JWTs rely on current-session validation. Successful
  reset clears recovery cookies and asks the user to sign in.
- Admin recovery is disabled by default and can be enabled in development.
  Reset preserves the role and Google links and adds a credential-free audit
  row in the same transaction. Production remains health-only.
- Flyway V8 adds the attempt and audit tables. Published V1 through V7
  match the checkpoint. Expired attempts can be replaced and pruned.
  Retain challenge history through the delivery window and cooldown.

## Offline verification

| Check | Observed result |
| --- | --- |
| Maven wrapper clean verify -o | Passed 263 tests, including 125 authentication tests, with zero failures, errors, or skips. |
| SQLite importer RegressionTest | Passed 20 checks, including 6 transaction and lock, 7 snapshot, and 7 destination checks. |
| JaCoCo overall | 96.10% line (1627/1693) and 91.39% branch (839/918). |
| JaCoCo authentication packages | 96.66% line (1072/1109) and 92.20% branch (520/564). |
| JaCoCo recovery controller and service | 98.17% line (161/164) and 99.05% branch (104/105). |
| Java target | Maven used release 17. The packaged main, admin, recovery service and recovery controller classes report major 61. The local JDK was 25.0.4.1. |
| Spring Boot JAR | Contains V1 through V8 and the password reset email template. Archive entry checks found no private marker, environment files, or API fixtures. |
| Git | Whitespace checks passed. The index is clean and changes remain in the working tree for review. |

The offline tests use mocked Gmail and Google. They check sanitized
response and MVC logging, cookie and CSRF contracts, account eligibility
filtering, OTP and authorization state transitions, and MIME content and
commit timing. The production gate denies all four endpoints with
development and administrator recovery flags set.

## PostgreSQL and live acceptance

AuthPostgresIT compiled with all 18 prior tests and six new recovery tests.
Existing migration checks now cover a fresh V8 schema and upgrade of a
populated V7 schema. Recovery tests cover concurrent request, resend, OTP
verification and password reset, reset versus login and refresh, rollback
on audit failure, administrator and Google identity preservation, expiry
and disablement, and persistent abuse limits. The owner-approved database
results are recorded below.

Live Gmail delivery and browser acceptance remain pending. The bounded
queues are in-process and best effort. Requests or emails can be lost on
process restart or saturation, and HTTP 202 is an acknowledgement.
Production administrator recovery requires approval of a stronger MFA
and recovery policy.

## Changed files

- Runtime configuration in .env.example, application-development.properties,
  ApiSecurityConfig and RegistrationConfig.
- Recovery entry points in PasswordRecoveryController and PasswordRecovery,
  with updates to RegistrationRequest, AuthRateLimiter, RefreshSessions,
  VerificationChallengeService, VerificationEmailDelivery and
  VerificationEmailSender.
- Migration V8__create_password_recovery.sql and the
  password-reset-email.html template.
- Test changes in PasswordRecoveryTest, VerificationChallengeServiceTest,
  TokenSecurityTest, ProductionEndpointGateTest, VerificationEmailSenderTest,
  VerificationEmailDeliveryTest and AuthPostgresIT.
- Four recovery HTTP fixtures, negative-tests.http and the API test README.
- [Recovery architecture](../03-design/password-recovery-architecture.md),
  [authentication architecture](../03-design/authentication-architecture.md),
  [database design](../03-design/authentication-database-design.md),
  [email preview](../previews/password-reset-email-preview.html) and
  [integration test plan](../testing/authentication-integration-test-plan.md).

## Owner-approved Neon verification

On 1 December 2026 the owner approved running the 24 prepared scenarios
against the pinned disposable auth-integration-test branch with the
existing private marker. The authenticated CLI confirmed the project,
disposable branch, excluded development and production branches, direct
endpoint, database and dedicated-role metadata. The private marker path and
ACL passed. Read-only JDBC preflight passed certificate and hostname
verification with sslmode=verify-full, database identity, both current and
session roles, and the independent marker match. PostgreSQL reported
backend ssl=false, recorded as diagnostic under the approved Neon policy.

### Focused security review

- Forgot-password and resend use the same status and response body for
  eligible and ineligible accounts. Cookie behavior depends on browser
  input and route. Account lookup, challenge creation, and mail run outside
  the delivery-request response path.
- Verification and reset return generic invalid-proof errors. Failed
  verification can take different database paths depending on eligibility,
  the existence of an attempt, and the browser binding. Response timing
  under realistic load was outside this run, so timing-based enumeration
  resistance for verification remains unmeasured.
- The OTP consumer checks PASSWORD_RESET, user, challenge identity, and
  browser binding. Reset authorization is bound to the same browser,
  consumed transactionally, and accepted only by the reset handler.
  Verification and reset have no token-minting path. Protected routes
  require a signed access JWT and current session.
- Development routes require the existing CSRF token and origin policy.
  Browser proof uses a host-only Secure, HttpOnly, SameSite=Strict cookie.
  Authorization uses the same flags with an explicit reset-only path.
  Successful reset expires both cookies. MVC debug output redacts bodies,
  and worker logs omit credentials and provider error payloads.
- Recovery issuance and redemption serialize on the user row. Login
  rechecks the hash under a share lock. A reset revokes session rows before
  updating refresh tokens so racing rotations cannot leave descendants.
  Delivery and verification quotas persist across replacements.
- Eligibility requires active verified password accounts. Role and Google
  links are preserved. Development administrator recovery defaults off,
  and production denies the four routes even when opt-in flags are set.

### Full execution and follow-up scope

The full run executed 24 scenarios with 16 passes, zero assertion failures,
eight errors, and zero skips. Fresh V1–V8 and the populated V7-to-V8 upgrade
passed, along with candidate OTP and reset concurrency, revocation against
racing password login and refresh, and recovery eligibility and expiry.
The runner logged large clock jumps, a closed JDBC connection following
SQLSTATE 08006, and DNS resolution and connection acquisition failures.
Seven scenarios errored during the interruption. The quota scenario ran for
99 seconds and hit its 60-second test deadline.

The follow-up adds catalog assertions for validated V8 constraints and the
two named indexes to the existing fresh migration scenario. Only the
quota test deadline was raised to 120 seconds, based on the observed 99-second
run and its repeated JDBC operations. The populated upgrade retains its
180-second deadline. Application code, migration SQL, and existing
assertions were preserved.

### PostgreSQL results by run

| Execution | Executed | Passed | Assertion failures | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: | ---: |
| Full suite | 24 | 16 | 0 | 8 | 0 |
| Focused rerun with catalog assertions | 9 | 9 | 0 | 0 | 0 |

All 24 distinct scenarios passed across the two executions. The focused
run passed the eight interrupted or timed-out cases and the enhanced fresh
migration scenario. Its catalog checks confirmed validated V8 digest
checks, foreign keys, primary and unique constraints, and both named
indexes. The administrator case confirmed that an audit insert failure
preserves the old hash, authorization, and session. A successful retry
revoked the prior session, wrote one audit row, and preserved role and
Google identity. The quota case passed with its revised test deadline.

The read-only inventory found zero generated schemas owned by the
dedicated role before and after the focused run. The launcher cleared its
process-local credentials. The disposable branch and private marker were
preserved. Test accounts and mail delivery were synthetic. Live browser
and mail acceptance remain pending.

### Final offline regression after the integration test changes

The Maven wrapper clean verify -o rerun passed 263 tests, including 125
authentication tests, with zero failures, errors or skips. The SQLite
importer rerun passed all 20 checks. The JaCoCo figures above were
reproduced. The packaged application entry points report Java 17 classfile
major 61. Archive entries include V1 through V8 and the recovery template
and exclude the private marker, environment files, and API fixtures.
Published V1 through V7 match the checkpoint. Git whitespace checks passed
and the index is clean.

### Acceptance still pending

- Owner administrator provisioning.
- Live Google Sign-In acceptance.
- Live Gmail acceptance for registration and password reset OTPs.
- Browser authentication and recovery acceptance.
- Production MFA and administrator recovery policy review.
- Production branch protection and deployment.

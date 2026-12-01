# GJN-AUTH-006 — administrator provisioning and API authorization

The starting commit was `b639e616a3e22ce8886399cca312ca5461968e11` on
`main`. The milestone removed the legacy development authorization bypass,
introduced the public job projection and protected job creation, private
job reads and application delivery using current server-side role and session
state. The existing cookie-backed JWT and Google authentication routes
retain their CSRF and CORS controls. Protected job and application routes
use a bearer header. Production remains health-only.

The owner CLI uses explicit activation and a certificate-verified PostgreSQL
connection. It verifies the database and login roles before writing. A
candidate row lock serializes promotion with competing provisioning and
login. The role change, previous session and token revocation, and the V7
audit event commit together. Registered accounts and Google-created users
remain candidates. Existing administrators may use or securely link Google
under the previous proof requirements.

Application email is bound to the verified candidate account before it
reaches the delivery service. The service enforces public eligibility and
uses the stored HR mailbox. The existing PDF, consent and mocked MIME
delivery regressions remain in the offline suite. Public reads omit all raw
job text, recruiter/contact records, URLs and source images. Authenticated
admin routes preserve the complete stored response and use no-store.

## Verification

The first complete offline verification passed 240 tests. Subsequent
changes added checks for restricted public labels, ineligible applications,
target validation and an audit write that returns an unexpected row count.
The importer reported all 20 local regression checks passing.

The final `./mvnw.cmd clean verify -o` passed **244 tests**, including
**106 authentication and authorization tests**, with zero failures, errors
or skips. JaCoCo reported **96.13% line and 90.24% branch** overall and
**96.83% line and 90.34% branch** for the authentication package. The job
and application controllers plus the public DTO measured **100% line and
94.74% branch**. The 18 PostgreSQL scenarios compiled with the test code.

Temurin 25.0.4.1 compiled for release 17. The packaged Boot JAR contained
Flyway V1–V7 and the application classes. Sampled classfiles had major
version 61. The archive contained no environment files or private marker.
The packaged admin command rejected a fictional invocation with activation
disabled and returned exit 2 before any database connection. Published
migrations V1–V6 were unchanged and the Git whitespace check passed.

The Java changes cover `GetJobNowApplication`, the owner provisioning
service, Spring Security, both Google account handlers, both job and email
controllers, the public job DTO, and the job and email services. API
fixtures cover public reads, administrator writes and reads, candidate
applications and rejected access. Existing authentication architecture,
database design, setup and integration documentation describe the new
contracts.

## PostgreSQL and owner review

The PostgreSQL profile compiles 18 scenarios. The 14 prior scenarios are
retained, and the migration fixtures now include V7. Four new cases verify
concurrent promotion and a single audit event, rollback when the audit
write fails, identity preservation and account eligibility, and the public
projection of a persisted private record. Remote execution was pending at
the implementation handoff. The owner-approved results are below.
The AUTH-005 result of 14 PostgreSQL passes applies to that published V6
checkpoint.

No real administrator was provisioned. The marker, live Google and Gmail
flows, application deployment and the production gate were outside this run.
Browser and Gmail acceptance remain pending. MFA and stronger administrator
step-up remain production considerations.

[Authorization contract](../03-design/authorization-architecture.md) ·
[Provisioning command](../setup/admin-provisioning-guide.md) ·
[Integration verification plan](../testing/authentication-integration-test-plan.md#gjn-auth-006-approval-checkpoint)

## Owner-approved PostgreSQL verification

The authenticated launcher confirmed project `crimson-night-08574717`,
branch `auth-integration-test` (`br-crimson-art-be1p218h`), both excluded
branch IDs, the pinned direct endpoint, database and dedicated role.
The private marker file passed the path and ACL checks. A read-only JDBC
connection verified the certificate and hostname with `verify-full`,
confirmed the database, current role and session role, and matched the
independently stored marker. The backend TLS flag was false and remained
diagnostic under the approved Neon policy. Internal transport encryption
was outside this check. The marker was neither replaced nor recorded.

The existing upgrade case now independently checks job and candidate
preservation after V7. The concurrent promotion case also checks the prior
access token's session lookup before and after promotion, and verifies the
owner CLI audit source. These changes strengthen the existing scenarios
without adding cases or changing the application.

### Focused security review

- The enabled filter chain gives the protected job and application routes
  explicit method and role rules. Other requests are denied by default.
  Production still has the health-only gate. The role seen by authorization
  comes from the joined live user and session, so a stale role claim cannot
  grant admin access.
- Promotion locks the selected account and commits the role change,
  session revocation, token revocation, and audit event together. Concurrent
  password and Google sign-ins serialize on the user row. Requests already
  admitted before revocation can finish with the permissions they had when
  admitted. A later protected lookup of an old session sees revocation.
- The admin CLI is activated explicitly before Spring or HTTP startup. It
  validates the fixed connection format and database identity. The audit row
  holds the account UUID and fixed transition metadata, with credentials
  excluded. Integration tests exercise the operation only on synthetic users.
- Application requests derive identity from the server-resolved candidate.
  Caller email mismatch and client-supplied recruiter fields are rejected
  before delivery. The stored HR address is the recipient. The public DTO
  remains limited to ID, filtered title, filtered company, status and creation
  time. Admin responses retain complete records under the admin rule and
  no-store cache policy.

GJN-JOB-001 must define and review richer public-safe job information.
This verification keeps the accepted five-field AUTH-006 response.

### First full integration run

The full `AuthPostgresIT` run executed 18 scenarios. Seventeen passed,
with zero assertion failures, one timeout error, and zero skips. All four
new AUTH-006 scenarios passed, including the rollback test and the check
that the pre-promotion access token lost its server-side session. The
fresh migration and populated V1 upgrade passed. The populated V5 case
applied V5, V6 and V7, but exceeded its 120-second fixture deadline before
all verification and teardown completed. The case took 140 seconds,
including interrupted teardown. Its initial connection-pool startup alone
took 51 seconds, and the run logged closed-pool-connection warnings.
Its suppressed cleanup error came from
the identity recheck during that interrupted teardown.

The correction raises only the fixture deadline for the three-stage
populated upgrade to 180 seconds. The application, migrations, assertions,
and isolation gate stay intact. The recovery launcher uses the same
authenticated preflight and independently checks the endpoint, database,
role and marker before removing only the exact generated schema from the
interrupted case. It then selects the timed-out case for a focused rerun.

The exact-schema cleanup succeeded and confirmed the schema was absent. The
first focused rerun applied through V6, then failed while Flyway tried to
query its current user at the start of V7. PostgreSQL JDBC reported a
connection reset, SQLSTATE `08006`. Teardown finished without a reported
cleanup error. The second focused run used the same fixture and timeout.
It passed, including the V7 audit migration and the checks for preserved
candidate, job and Google identity data. Normal teardown completed.

| PostgreSQL execution | Executed | Passed | Assertion failures | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: | ---: |
| Full suite | 18 | 17 | 0 | 1 timeout | 0 |
| First focused rerun | 1 | 0 | 0 | 1 connection reset | 0 |
| Second focused rerun | 1 | 1 | 0 | 0 | 0 |

All 18 distinct scenarios passed across the full and focused runs. Only
generated fixture schemas were used. Normal teardown dropped its fixture
schemas, the interrupted schema was separately confirmed absent, and the
launcher cleared its process-local credentials. The disposable branch and
private marker remain available. No real account was promoted.

The final offline rebuild after the fixture changes passed 244 tests,
including 106 authentication and authorization tests, with zero failures,
errors or skips. The importer passed 20 checks. JaCoCo remained at 96.13%
line and 90.24% branch overall, and 96.83% line and 90.34% branch for
authentication. The packaged JAR contained Flyway V1–V7 and classfile
major 61 for the application and admin provisioning entry points. The
archive contained no private marker, environment files or API fixtures.
Published migrations V1–V6 remained unchanged. Git whitespace checks
passed, and the worktree remains unstaged for owner review.

## Remaining acceptance and production work

Actual owner administrator provisioning, live Google Sign-In, browser
authentication acceptance and live Gmail OTP acceptance remain pending.
Production MFA and stronger administrator step-up remain security design
considerations. Production branch protection and deployment are pending.

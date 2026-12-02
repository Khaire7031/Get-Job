# Get Job Now

## Run locally with Neon PostgreSQL

Use JDK 17 or newer and a Neon development branch with a read-write compute.
The default Spring profile is `development`.
In the Neon connection dialog, select that branch and disable connection
pooling to obtain the direct endpoint. Add these entries to the existing
project-root `.env` alongside the Gmail settings.

```properties
DB_URL=jdbc:postgresql://your-development-direct-host/your-database?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory
DB_USERNAME=replace-with-development-role
DB_PASSWORD=replace-with-development-password
```

Use the direct host and database from Neon. The example uses Java's default
certificate trust store and verifies the server hostname. Put the credentials
in their own entries. The local file uses Java properties syntax. Process
environment settings take precedence over the file.

```powershell
.\mvnw.cmd clean verify
.\mvnw.cmd spring-boot:run
```

Development runs Flyway on startup, then Hibernate validates the schema. If
the development target already has application tables and no Flyway history,
review that schema before starting.

The first connection after compute suspension can take longer. If startup
times out, check compute status, direct-host reachability and TLS trust.
For authentication failures, confirm that the role and password belong to the
selected branch and check for process environment overrides. The SQLite data
import is a separate step. Keep the original SQLite file and its backup.

## Render staging preparation

Use the [Stage A deployment guide](docs/05-deploy/render-deployment-guide.md)
and [operational runbook](docs/05-deploy/backend-deployment-runbook.md).
The `staging` profile serves only GET and HEAD `/health`, validates the
database schema and leaves Flyway off at startup. Render supplies `PORT`.
Local development defaults to port 3000.

## Production runtime and migrations

Set `SPRING_PROFILES_ACTIVE=production` explicitly in the hosting environment
along with `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` for production. The
runtime requires all three values from the process environment and loads no
local development `.env`. Configure Gmail through the existing process
variables when needed.

Use a direct PostgreSQL JDBC URL with a DNS hostname and exactly the TLS
parameters shown above, in that order. Put credentials in separate variables.
This enables certificate and hostname verification with Java's trust store.
Conflicting datasource and JDBC driver overrides fail startup. Configure the
trusted CA in the JVM trust store if the endpoint requires one.

- **Application runtime** uses a role with day-to-day access to jobs and
  validates the deployed schema. Startup Flyway and Flyway clean are disabled.
- **Approved schema migration** is a separate deployment job. After reviewing
  the production target and existing Flyway history, run the compatible Flyway
  tool against the reviewed SQL from `src/main/resources/db/migration` using
  certificate-verified TLS and a separate role granted migration privileges.
  Keep clean disabled. Review Flyway history before starting the runtime.
- **Production data migration** needs its own approval, an exact snapshot and
  baseline, a dry run, reconciliation and rollback planning. The current
  importer intentionally refuses production endpoints.

## Import preserved SQLite jobs into development

The standalone importer pins the approved Neon development endpoint and role
and reads the supplied local environment file. It does not use process overrides
or run at application startup. Run the following from the repository root
using JDK 17 or newer. Maven's normal build resolves the PostgreSQL and Jackson
libraries. Fetch SQLite JDBC into the same local Maven repository separately.

Set `MIGRATION_EXPECTED_DB_ROLE` in the private local environment file to
the independently approved development role. The importer compares that
setting to `DB_USERNAME` before connecting and checks both PostgreSQL's
authenticated and active roles before opening a migration write transaction.
Treat the expected role as a fixed destination setting when changing
connection credentials. Spring Boot does not use this setting.

```powershell
.\mvnw.cmd clean verify
.\mvnw.cmd dependency:get "-Dartifact=org.xerial:sqlite-jdbc:3.50.3.0" "-Dtransitive=false"

$snapshot = 'C:\path\to\restricted-backup\getjobnow.db'
$baseline = 'C:\path\to\restricted-backup\sqlite-api-baseline.v1.json'
$importer = '.\tools\sqlite-migration\Import-JobPosts.ps1'
& $importer -Mode RegressionTest
& $importer -Mode SelfTest
& $importer -Mode DryRun -Backup $snapshot -Baseline $baseline
& $importer -Mode Import -Backup $snapshot -Baseline $baseline
```

Keep the consistent SQLite backup and version-1 baseline in a restricted
directory outside the checkout. To regenerate a baseline, start the original
SQLite application on loopback against that backup in read-only mode. Hash
the backup with `Get-FileHash -Algorithm SHA256` before and after capturing
the original API's job list. If the hashes differ, discard the capture and
repeat from a consistent backup. Save one JSON object with integer `version`
set to `1`, the verified hash as string `snapshotSha256`, and a `rows` array
containing only each original response's `id`, `createdAt` and `updatedAt`.
Keep the timestamp strings and nulls exactly as returned by the original
application, without timezone conversion or console display. Legacy baselines
lack this binding and must be recaptured through the original SQLite read path.
If the wrapper cannot locate the driver JARs, point `-MavenRepository` to the
repository used by Maven.

Review the dry-run counts before importing. The importer verifies the source
integrity, Flyway V1 and the PostgreSQL schema. It inserts missing UUIDs in
one transaction and skips a UUID only when all fields match. A conflicting
UUID or URL aborts the transaction. For a verification rerun, expect zero
inserts and the existing rows to count as identical. `SelfTest` uses a
session-local temporary table on development to verify conflict rollback.
`RegressionTest` uses fictional SQLite files and mocked JDBC with no database
server. The normal Maven verification runs service and profile tests without
Neon. Each importer lock wait is limited to five seconds. A lock timeout
aborts the transaction. If a commit outcome is uncertain, verify the
destination before rerunning.

The current URL uniqueness constraint uses PostgreSQL's B-tree index. Typical
job permalinks are small, but an unusually large incompressible URL can exceed
the index limit and trigger a database error. The API currently has no URL
length validation. Define and test an explicit URL policy before changing HTTP
behavior or the schema. [PostgreSQL B-tree limits](https://www.postgresql.org/docs/18/btree.html)

## Configure Gmail locally

Use `.env.example` as a reference for the three Google OAuth settings.
Add any missing settings to the same project-root `.env` used for PostgreSQL.
Use one unquoted `NAME=value` entry per line, without an `export` prefix.

If you previously kept credentials under `src/main/resources/.env`, enter
their replacements in the project-root `.env`. Maven excludes the resource
copy from the packaged application.

With a JDK installed and available to Maven, run this from Windows PowerShell
in the project root:

```powershell
.\mvnw.cmd spring-boot:run
```

In VS Code, open the project folder. Edit `.env` using the editor, then open an
integrated PowerShell terminal in the project root and run the same command.
If launching with the Java debugger, use the project root as the working directory.

In production, set `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, and
`GOOGLE_REFRESH_TOKEN` in the hosting platform's environment settings.
Process environment variables take precedence over entries in `.env`.
The application can start without Gmail credentials. Sending an application
email requires all three settings.

## Automated and manual tests

Run the default suite from PowerShell:

```powershell
.\mvnw.cmd clean verify
.\tools\sqlite-migration\Import-JobPosts.ps1 -Mode RegressionTest
```

Maven runs JUnit Jupiter service and configuration tests and MockMvc controller
slices. Tests use fictional configuration and mocked external dependencies.
The importer regression command runs separately with its cached JDBC and
Jackson dependencies, as described in the importer section above.

After `verify`, open `target/site/jacoco/index.html` for coverage by package,
class, and method. The XML report is `target/site/jacoco/jacoco.xml`.
Name test classes `*Test` or `*Tests`, mirror the production packages, and
name each method for the scenario and expected behavior.

The [manual API fixtures](api-tests/README.md) use VS Code REST Client and
default to `http://localhost:3000`. Use an isolated database for job writes.
Run successful email checks through the mocked automated tests or a local
application with a mocked Gmail transport. A running application with Gmail
credentials can deliver real mail.

The proposed PostgreSQL suite uses a separate Maven Failsafe profile and a
disposable PostgreSQL 18 Testcontainers instance. It will cover Flyway,
Hibernate validation, persistence, and transaction behavior. The profile is
pending Docker-backed verification. The default suite requires neither Docker
nor a live database.

## Submit a job application

Send `POST /email/send` as `multipart/form-data` with exactly two parts.

| Part | Content type | Required contents |
| --- | --- | --- |
| `application` | `application/json` | `jobId` (UUID), `candidateName`, `candidateEmail`, `phone`, and `replySharingConsent: true` |
| `resume` | `application/pdf` | A readable, unencrypted PDF of at most 5,242,880 bytes |

Optional application fields are `linkedin`, `github`, `leetcode`, `hackerrank`, and
`geeksforgeeks`. Supply absolute HTTP or HTTPS URLs. The full request limit is
6,291,456 bytes. Migrate JSON-only callers to multipart and upload the resume
bytes in place of the retired `resumeLink`. Success remains HTTP 200 with
`Application email sent successfully!`.

The service reads the recruiter address from the job, sends from the configured
Gmail account, and copies the candidate when their mailbox is distinct from
the recruiter. The candidate and platform appear in Reply-To, with duplicates
removed. Ask the candidate to affirmatively accept this disclosure before
submission.

> I understand that this application is sent through Get Job Now and that
> recruiter replies may also be received by Get Job Now for application-related
> communication.

Recruiter replies can contain personal or confidential information. How Reply
and Reply All populate recipients depends on the mail client. Keep the email
endpoint private until authentication, authorization, rate limits, abuse
prevention, and privacy controls are implemented.

Resume checks include the size, PDF signature and structural parsing, and reject
encrypted PDFs. Structural validation does not provide malware scanning.
Resumes are used for delivery and are not permanently stored by the application.
Configure the authorized sender, platform contact, logo link, and social URLs
with the non-secret `email.*` properties. Gmail still uses the existing OAuth
Testing configuration and `gmail.send` scope.

Errors include an HTTP status, a safe detail, and a stable `code` in
`application/problem+json`. Typical responses are 400 for invalid application or
PDF structure, 404 for a missing job, 409 for duplicate job creation, 413 for an
oversized upload, 415 for an unsupported format, 422 for unusable stored job
data, 502 for an upstream failure, 503 for missing email configuration, and 500
for unexpected failures. New job records require a title and company. Optional
recruiter and source fields are validated when supplied.

Use the [REST Client fixtures](api-tests/README.md) with a synthetic resume.
Open the [offline email preview](docs/previews/application-email-preview.html)
for the fictional rendering. To regenerate it, run
`.mvnw.cmd -Dtest=EmailTemplateTest -Dgjn.generatePreview=true test`.
Browser rendering does not verify Gmail or Outlook rendering. Live delivery
and reply behavior require a separately approved controlled test.

### Optional professional introduction

Applications may include `education` and `institution` (150 characters each),
`experienceSummary` (500 characters), `skills` (12 items of up to 60 characters),
and `certifications` (five items of up to 150 characters). List entries must
be nonblank strings. The API rejects unsafe controls and accepts Unicode
text. Missing, null, and empty optional fields leave the corresponding
information out of the email. Lists are trimmed and deduplicated
case-insensitively for rendering. List only certifications you hold and
write experience summaries as first-person sentences.

The same candidate-supplied facts appear in HTML and plain text. Phone and
email appear in the compact text-only signature. The recruiter strip carries
the original listing link when available, explains reply addressing, and
links to the support contact. The footer uses the supplied logo and social
icons. Open the [full preview](docs/previews/application-email-preview.html)
or the [minimal preview](docs/previews/application-email-minimal-preview.html)
to review both paths.

## Candidate registration (controlled development only)

GJN-AUTH-003 adds email verification, resend and account activation to the
opt-in `/api/auth` endpoints. Use disposable local PostgreSQL with V2 through V4.
Set `GJN_AUTH_REGISTRATION_ENABLED=true` and provide a private standard Base64
HMAC key generated from at least 32 cryptographically random bytes.
Keep `GJN_AUTH_OTP_DELIVERY_ENABLED=false` for offline testing. Live Gmail
delivery needs separate approval. The application email flow is separate.

Register with name, email and password, then enter the six-digit code in the
same browser. Use same-origin HTTPS so the browser can carry the Secure,
HttpOnly registration cookie automatically. The email reference is for support
and is not a form field. Verification preserves the registration password,
consumes the code and activates the account without issuing a JWT or session.

The browser proof expires after 30 minutes. The OTP defaults to five minutes
with five attempts. Use resend in the same browser after the 60-second cooldown.
If you lost the cookie or received a code for an unsolicited signup, submit
your own registration after the cooldown. A replacement respects the same
five-per-hour delivery limit. Every registration and resend returns a generic
202 on normal processing, even if delivery was suppressed or failed.

See the [auth architecture](docs/03-design/authentication-architecture.md),
[REST fixtures](api-tests/README.md) and the
[offline transactional email preview](docs/previews/verification-email-preview.html).
Production startup Flyway safeguards are unchanged.

## Password recovery (controlled development only)

Use same-origin HTTPS and the authentication CSRF token for forgot password,
OTP resend, OTP verification, and password reset. The six-digit code expires
after ten minutes by default. Verification issues a five-minute, browser-bound
authorization. A successful reset revokes existing sessions and requires
sign-in with the new password. Active, verified accounts need an existing
password to qualify. Google-only accounts continue to use Google Sign-In.
Administrator recovery defaults off and can be enabled only in development.
Production remains health-only, and live OTP delivery defaults off.

[Recovery architecture](docs/03-design/password-recovery-architecture.md) |
[API fixtures](api-tests/README.md#password-recovery-fixtures) |
[Verification evidence](docs/codex-evidence/GJN-AUTH-007.md)

## JWT login and refresh (controlled development only)

Apply the current Flyway migrations through V8 to an approved disposable PostgreSQL database. Enable `GJN_AUTH_JWT_ENABLED=true` as well
as registration. Set `GJN_AUTH_JWT_SIGNING_KEY` to at least 32 independently
generated random bytes encoded as standard Base64. Keep this key separate
from the OTP key. Keep live OTP delivery off. Serve the API and browser
client on the same trusted HTTPS origin, such as a local reverse proxy with
a locally trusted certificate. Keep Secure cookies enabled.

Bootstrap with `GET /api/auth/csrf` before login, refresh or logout and send
the returned token in `X-CSRF-TOKEN`. Fetch a new one after login or logout.
Keep the 15-minute bearer token in frontend memory. The browser stores the
rotating refresh cookie. Only successful refresh renews the 24-hour idle
window, within a seven-day absolute limit. A replay revokes the whole family.
`GET /api/auth/me` reads current account and session state.
See the [JWT design](docs/03-design/authentication-architecture.md) and
[REST fixtures](api-tests/README.md).

Production exposes health only. In development, anyone can read public job
details and skills. Admin bearer sessions can create, replace, change status and archive jobs.
Candidate bearer sessions can submit applications using the verified account
identity. [Job API guide](docs/04-build/job-management-api-guide.md)
[Authorization architecture](docs/03-design/authorization-architecture.md) ·
[Owner provisioning guide](docs/setup/admin-provisioning-guide.md)

## Google Sign-In in development

Candidates can sign in with Google, create passwordless accounts, or link an
existing account after signing in and confirming their password. Google
Sign-In is disabled by default. The setup guide covers the Google web client,
same-origin browser flow, and third-party mailbox verification.
[Google Sign-In setup](docs/setup/google-sign-in-setup.md)

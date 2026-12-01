# GJN-INT-001 — Authentication integration test plan

Prepared on 30 November 2026. The commands in the execution sections are for a later approved run. Keep the existing `.env`, projects, credentials and production data outside this workflow.

Phase 2 has since verified all nine PostgreSQL scenarios on the disposable
Neon branch across the full run and focused upgrade retry. See the current
Phase 2 results below. The earlier fallback notes describe preparation.
Phase 3 remains at HTTPS preflight.

## Environment choice

| Option | Role in the plan |
| --- | --- |
| Dedicated local PostgreSQL | First choice. Run native PostgreSQL in a new loopback-only cluster. Use the same major version as the intended integration target once the owner confirms it. |
| PostgreSQL Testcontainers | Suitable once a supported runtime is available. An ephemeral container improves process isolation. The same suite can also use a disposable PostgreSQL container published on loopback. No Testcontainers dependency or image pull was added. |
| Disposable Neon branch | Fallback for managed PostgreSQL and the manual end-to-end flow. Use `auth-integration-test` with a confirmed development parent and separate empty databases. The automated Maven suite intentionally refuses remote targets. |

No PostgreSQL executables, Docker, Podman or Neon CLI were found. Windows exposes a WSL launcher, but WSL is uninstalled. Local PostgreSQL, container and HTTPS tooling availability must be resolved before execution.

## Local PostgreSQL setup and run

Install or start a separately approved disposable PostgreSQL cluster listening only at `127.0.0.1:55432`. Never forward that port to another environment. In a private `psql` session with the cluster administrator, create the dedicated non-superuser account and database. The password prompt avoids saving a plaintext password into SQL history.

```sql
CREATE ROLE gjn_auth_it LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE;
\password gjn_auth_it
CREATE DATABASE gjn_auth_integration OWNER gjn_auth_it;
REVOKE CONNECT ON DATABASE gjn_auth_integration FROM PUBLIC;
GRANT CONNECT ON DATABASE gjn_auth_integration TO gjn_auth_it;
\connect gjn_auth_integration
CREATE TABLE public.gjn_auth_integration_marker (marker uuid PRIMARY KEY);
GRANT SELECT ON public.gjn_auth_integration_marker TO gjn_auth_it;
```

Generate a unique UUID with `[guid]::NewGuid()`. On that exact database insert it using `INSERT INTO public.gjn_auth_integration_marker(marker) VALUES ('<generated UUID>');`. Set the following in a disposable PowerShell process only. Supply the same UUID. Keep the role unique to this cluster.

```powershell
$env:GJN_IT_MODE = 'local-disposable'
$env:GJN_IT_PG_PORT = '55432'
$env:GJN_IT_MARKER = '<generated UUID>'
$secret = Read-Host 'Dedicated local PostgreSQL role password' -AsSecureString
try {
    $env:GJN_IT_PG_PASSWORD = [Net.NetworkCredential]::new('', $secret).Password
    .\mvnw.cmd -o -Pauth-postgres-integration "-Dtest=AuthPostgresIT" test
} finally {
    Remove-Item Env:GJN_IT_PG_PASSWORD,Env:GJN_IT_MODE,Env:GJN_IT_PG_PORT,Env:GJN_IT_MARKER -ErrorAction SilentlyContinue
    $secret.Dispose()
}
```

The profile and explicit opt-in are both required. The fixture constructs a loopback JDBC URL with fixed database and role names. It does not inspect the application datasource settings or import `.env`. It verifies the database, identity and marker through a read-only query before DDL. Use PostgreSQL TLS for a remote test. Loopback-only JDBC in this fixture uses a dedicated isolated cluster without TLS and is unsuitable for port forwarding. Two UUID-named schemas isolate clean installation and upgrade. Each uses direct PostgreSQL with a pool of up to four connections. Flyway clean is disabled. Cleanup rechecks the marker before dropping only those generated schemas. If interrupted, use the same disposable database and verify the exact generated schema IDs before separately approving any manual cleanup. Otherwise discard the entire disposable cluster.

| Prepared test | Expected result |
| --- | --- |
| Fresh V1–V6 and V1-to-V6 upgrade with a fictional job | Both paths validate. The seeded V1 row survives. Hibernate validates mappings on the fresh schema. |
| Populated V5 to V6 | Exactly one migration runs. Seeded job, candidate and linked identity survive. The new attempt table and expiry index exist and identity uniqueness and foreign keys still reject invalid writes. |
| Google pending conversion and account linking | Conversion removes the old password and OTP. Linking preserves the existing password and identity owner. Disabled accounts cannot sign in. |
| Concurrent Google identity creation and nonce use | At most one user is created for the subject, a losing insert rolls back, and exactly one concurrent nonce claim succeeds. |
| Third-party mailbox proof | A new identity requires a bound mailbox code and cannot replay a consumed code. |
| Concurrent duplicate registration and unique constraint | One normalized candidate and bound challenge. Direct duplicate insertion is rejected. |
| Browser binding, failed attempt and concurrent activation | Wrong browser cannot consume. Wrong code counter persists. Exactly one activation succeeds and preserves the original Argon2id hash. |
| Concurrent resend | One replacement in the cooldown window, with the previous challenge invalidated. |
| Concurrent refresh and replay | One replacement is minted. Replay commits family revocation before the rejection reaches the caller. No other descendant is created. |
| Logout and deadlines | Logout is repeatable, affects only the selected family, and prevents later access and refresh. Idle and absolute expiry deny refresh. |
| Rollback | Registration, challenge and email scheduling roll back. OTP consumption and refresh rotation roll back without losing the original proof. |

The test uses the production repository and services with Hibernate, Flyway, real transactions and PostgreSQL. It injects a controlled clock and a capture-only delivery sender. It never contacts Gmail. Normal `clean verify -o` compiles but does not select `AuthPostgresIT`.

## Neon fallback after separate approval

The development parent identity is **unverified**. Resolve it with the owner. A name such as `development` is only a candidate, and an omitted parent can select the default branch. If the owner cannot identify an approved nonproduction parent, stop and request a separately approved empty project or branch. Use schema-only branching and create fresh databases so service checks never target an inherited database. Do not inspect inherited data. [Neon branches CLI](https://neon.com/docs/cli/branches)

After owner approval for control-plane access, look up and verify immutable IDs. Never let Neon choose the project or parent implicitly.

```powershell
neon branches list --project-id $projectId
neon branches get $developmentId --project-id $projectId
$expiresAt = [DateTime]::UtcNow.AddDays(1).ToString('yyyy-MM-ddTHH:mm:ssZ')
neon branches create --project-id $projectId --parent $developmentId --name auth-integration-test --schema-only --expires-at $expiresAt --suspend-timeout 300 --no-secrets
neon branches get $integrationId --project-id $projectId
```

Set `$integrationId` to the newly returned branch ID and confirm name, parent, expiry and direct read-write endpoint before provisioning. Create a dedicated branch-only migration owner, then create two independent databases. Capture role creation output privately or use the Console. CLI creation prints generated passwords if output is displayed. Set up separately scoped runtime DML credentials through the Console or the scoped roles command, and revoke unwanted access to the two databases. Do not reuse development or production role credentials. [Neon roles CLI](https://neon.com/docs/cli/roles) · [Neon databases CLI](https://neon.com/docs/cli/databases)

```powershell
$migrationRole = neon roles create --project-id $projectId --branch $integrationId --name gjn_auth_it_migrator --access admin --output json | ConvertFrom-Json
neon databases create --project-id $projectId --branch $integrationId --name gjn_auth_it_fresh --owner-name gjn_auth_it_migrator
neon databases create --project-id $projectId --branch $integrationId --name gjn_auth_it_upgrade --owner-name gjn_auth_it_migrator
$runtimeRole = neon roles create --project-id $projectId --branch $integrationId --name gjn_auth_it_runtime --access read_write --database gjn_auth_it_fresh --output json | ConvertFrom-Json
```

Obtain the direct host from branch details. If using the CLI to retrieve the URL, capture it in a private variable, never print it, and verify branch, database, role and direct host. Use `sslmode=verify-full` with Java trust, `sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory`, and separate username/password settings. Use direct connections for Flyway and the initial runtime acceptance baseline, with pool max four, idle minimum zero and connection timeouts sized for cold start. Evaluate pooling separately if needed. Do not disable certificate verification. [Neon connection-string CLI](https://neon.com/docs/cli/connection-string)

For each separately approved Flyway command, confirm the direct host and database in process-local `FLYWAY_URL`, `FLYWAY_USER` and `FLYWAY_PASSWORD`. Use a preinstalled compatible Flyway CLI with PostgreSQL support and `FLYWAY_CLEAN_DISABLED=true`. Run from the repository root. In the fresh database run `flyway -locations=filesystem:src/main/resources/db/migration migrate` and then the same command with `validate`. In the upgrade database run `flyway -locations=filesystem:src/main/resources/db/migration -target=1 migrate`. In that exact target seed `INSERT INTO job_posts(id, job_title) VALUES ('00000000-0000-4000-8000-000000000001', 'Synthetic legacy job');`. Run the full migrate and validate commands and confirm the fictional row survives. Never baseline or repair an inherited schema. Run the manual HTTP acceptance against the fresh database with the runtime role. The local automated suite does not support a Neon URL.

Confirm quota, remaining compute, storage, egress, restore-history and budget in the owner’s Console. As checked on 30 November 2026, the published Free plan lists ten branches per project, 100 monthly CU-hours and 1 GB per project. Published Launch and Scale allowances include ten and 25 branches, respectively, with additional branches billed per hour. These terms can change and are not a quote for this project. Set an expiration and leave scale-to-zero enabled. [Neon pricing](https://neon.com/pricing)

For approved rollback or cleanup, stop the app, clear process credential variables and discard the test branch. Confirm the exact branch ID again before `neon branches delete $integrationId --project-id $projectId`. Never reset, delete or change the parent. Branch deletion removes the disposable database and fixture data. Do not export tokens, OTPs or user data. [Neon branches CLI](https://neon.com/docs/cli/branches)

## Windows and VS Code HTTPS

After approval, run the packaged app on `127.0.0.1:8080` from an empty scratch directory to avoid importing the repository `.env`. Use process-local disposable database settings and separate randomly generated OTP/JWT keys. For a local backend, use a separate disposable database or the dedicated test database with a new empty application schema, independent from the generated test schemas. Confirm the actual target before starting. The app enables development Flyway startup.

```powershell
$jar = (Resolve-Path .\target\Get-Job-Now-0.0.1-SNAPSHOT.jar).Path
# Set DB_URL, DB_USERNAME and DB_PASSWORD in this process to the verified disposable target.
# Set GJN_AUTH_OTP_HMAC_KEY and GJN_AUTH_JWT_SIGNING_KEY privately to distinct random Base64 values.
$env:GJN_AUTH_REGISTRATION_ENABLED = 'true'
$env:GJN_AUTH_JWT_ENABLED = 'true'
$env:GJN_AUTH_OTP_DELIVERY_ENABLED = 'false'
Push-Location $scratch
try {
    java -jar $jar --spring.profiles.active=development --server.address=127.0.0.1 --server.port=8080 --server.forward-headers-strategy=framework
} finally {
    Pop-Location
}
```

From the repository root in a separate process, set `GJN_IT_CADDY_STORAGE` to a dedicated writable scratch path with no spaces, run `caddy validate --config tools/auth-integration/Caddyfile --adapter caddyfile`, then `caddy run --config tools/auth-integration/Caddyfile --adapter caddyfile`. The proxy binds only IPv4 loopback, with a local CA and no admin API. The app must honor the proxy’s forwarded HTTPS scheme so the same-origin CORS check matches `https://localhost:8443`. Use only the proxy from the browser. [Caddy TLS](https://caddyserver.com/docs/caddyfile/directives/tls) · [Spring Boot forwarded headers](https://docs.spring.io/spring-boot/how-to/webserver.html#howto.webserver.use-behind-a-proxy-server)

The proxy skips automatic trust installation. After separate trust approval, confirm the root under the configured storage directory (`pki/authorities/local/root.crt`) belongs to the new proxy, and use `Import-Certificate -FilePath $root -CertStoreLocation Cert:\CurrentUser\Root`. Record the returned thumbprint for cleanup. Never trust another host’s root or copy the private key. Edge/Chrome can use Windows trust. For VS Code Remote or other Node environments that lack the Windows root, launch VS Code with `NODE_EXTRA_CA_CERTS` set to the verified root path before process startup. Keep TLS verification enabled. Use the exact hostname `localhost`, never substitute the IP in the browser. Stop both processes and remove only the test root identified by its recorded thumbprint after approval. [Caddy trust and untrust](https://caddyserver.com/docs/command-line#caddy-trust)

Open `https://localhost:8443/__auth-test`. The harness is served by the loopback tooling outside the application JAR. It holds access and CSRF values only in memory and shows status codes instead of user or token values. It clears the password and OTP inputs after requests. Use a fresh disposable browser profile and decline credential-save prompts. If a REST client fails to keep Secure cookies, use the browser harness. In the REST Client, reuse the same cookie jar and origin across files, fetch the named CSRF bootstrap before the corresponding request and recapture it after login/logout. Avoid retaining request history or exporting HAR files from the test session.

## Gmail acceptance after separate approval

1. Use an address owned and controlled by the owner and a fictional name. Keep the backend loopback-only, on the disposable target. Leave legacy email sending disabled. Keep the ordinary harness in fake/off mode until approval.
2. For a single approved live OTP test, supply existing Gmail sender settings and OAuth credentials through the approved private process configuration, set `GJN_AUTH_OTP_DELIVERY_ENABLED=true` and restart that disposable instance. Confirm no actual credentials were added to any file or command transcript.
3. Register once. A `202` indicates acceptance of the request, with delivery queued after commit. Confirm receipt in the owner’s mailbox. Check From display name `Get Job Now` and the authorized sender, the single To recipient, subject `Verify your email address – Get Job Now`, code, stated validity, plain text/HTML, and local logo. There should be no CC or PDF. Never save OTP, MIME source or full mailbox identifiers in shared evidence.
4. Verify in the original browser, then log in using the original registration password. Record status codes and elapsed delivery time. Return delivery to off and clear process configuration at the end.
5. If OAuth is stale or revoked, stop. The app deliberately logs a generic delivery failure and does not retry. Check the approval and configured sender privately. Ask the owner to renew the existing Gmail grant via the approved OAuth workflow, using the existing approved scope, then restart and request a new OTP after cooldown. No credential recovery, rotation or OAuth calls are part of this preparation.

## End-to-end acceptance

| Step | Request and expected result |
| --- | --- |
| Register | `POST /api/auth/register` with name, email, password. Generic `202` message and browser registration cookie. |
| Receive or replace OTP | Controlled delivery above. Optional `POST /api/auth/resend-otp` with email in the same browser. Generic `202`, replacement subject to cooldown and hourly limits. |
| Verify | `POST /api/auth/verify-email` with email and six-character OTP, original cookie automatically attached. `204`, registration cookie deletion and no access token. Unrelated browser or spent OTP gives `400 invalid_verification`. |
| Bootstrap and log in | `GET /api/auth/csrf` returns `200`, `headerName` and masked `token`. `POST /api/auth/login` with email, original password, matching CSRF header and cookie. `200`, `accessToken`, `tokenType`, `expiresIn`, safe `user` and separate Secure HttpOnly Strict refresh cookie. Bad credentials get `401 invalid_credentials`. |
| Read identity | `GET /api/auth/me` with in-memory bearer. `200` and safe identity fields, including `emailVerified`. |
| Refresh | Bootstrap again after login. `POST /api/auth/refresh` with CSRF and cookie. `200`, same response shape as login with replacement refresh cookie. |
| Replay and revoke | Present the saved pre-rotation cookie only in an isolated test jar. `401 authentication_required`. The replacement refresh cookie and bearer must also receive `401`. |
| Log in again | Bootstrap and log in again. `200` with a new family. |
| Logout | `POST /api/auth/logout` with fresh bootstrap and cookie. `204`, refresh cookie deletion, former bearer and saved refresh cookie get `401`. Bootstrap again and repeat logout for idempotence. |

The PowerShell 7 command `pwsh -NoProfile -File .\tools\auth-integration\Test-LocalAuthSession.ps1 -ApprovedLocalRun` can exercise login through logout for an already activated fictional account on the approved loopback HTTPS backend. It copies cookies only between in-memory jars, compares rotation without exposing values, and prints status-only success. Run outside transcripts, HTTP debugging and header logging. The replay fixture asserts the expected revocation of the deliberately isolated session.

## Explicit approval checkpoints

1. Provision the local PostgreSQL cluster or container and execute the profile command against the marked disposable database.
2. If using Neon, approve project and exact development parent lookup, branch/role/database creation, the fresh and upgrade Flyway operations, runtime access, cost/expiration, and deletion of the exact child branch.
3. Approve running the local HTTPS tooling, installing/removing the specific local CA root, and exercising the browser/PowerShell acceptance flow.
4. Separately approve one live OTP to an owner-controlled mailbox and any OAuth credential renewal needed. Keep delivery off otherwise. None of these execution steps ran during GJN-INT-001.

## Phase 2 initial preflight (historical)

The approved project is Get Job Now (`crimson-night-08574717`). The named
development parent must resolve to `br-rapid-resonance-be8w29w7`. The
production branch `br-broad-pine-bec1uzvl` is excluded. The proposed child is
`auth-integration-test`. Stop at any mismatch. None of the identities or the
account limits was verified against current Neon metadata during Phase 2
because no authenticated control-plane credential was available.

Use only a schema-only child and a new empty disposable database after
reviewing data sensitivity and quota. Do not substitute a full clone. Before
enabling remote execution in the test fixture, verify the child ID and direct
endpoint from the same project, require certificate-verified TLS, and retain
the database, role and marker checks before DDL. The existing Maven profile
continues to reject remote endpoints. No child exists from this attempt. If
one is later created, retain it for controlled acceptance and seek separate
approval for deletion.

## Phase 2 verified Neon target

The authenticated CLI verified the Get Job Now project and the exact
development and production IDs. The organization is on the Free plan.
Before provisioning, two branches existed and project metadata showed
3,758 compute seconds consumed. The selected route avoids copying parent
records. Neon schema-only creation uses development as its schema source
and reports the new branch as an independent root with init_source
parent-schema. Production has no Neon Protected flag in returned metadata
and was independently excluded by ID and endpoint. No database read was
made against either existing branch.

The verified disposable root is auth-integration-test
(br-crimson-art-be1p218h). Its direct read-write endpoint is
ep-wispy-lake-be5tqix0.c-9.us-east-2.aws.neon.tech, distinct from the two
existing endpoints. The test adapter pins that hostname for neon-disposable
mode and constructs its own JDBC URL with verify-full using the existing
Java trust store. It still requires the Maven profile, fixed database
gjn_auth_integration, dedicated role gjn_auth_it and the locally supplied
marker before any test DDL. Confirm the branch and endpoint again before
each future run. Keep test environment variables process-local and do not
use the repository environment file. Use the authenticated Windows launcher
documented below for Neon. It passes the verified target and private marker
to the integration Maven process. The suite creates and cleans only random
fixture schemas.

Keep the branch for the next acceptance phase. After separate deletion
approval, reverify the ID and run neon branches delete
br-crimson-art-be1p218h --project-id crimson-night-08574717. Browser trust and
Gmail execution remain separate approval checkpoints.

### Observed Phase 2 execution

The full live run exercised all nine scenarios. Eight passed and the
V1-upgrade case exceeded the original 60-second test deadline. That case
passed its focused rerun with a 120-second fixture deadline and identical
assertions, including Flyway validation and the V1 seed-row check.
The adapter now selects the fixture schema on each established connection.
No V1–V5 migration SQL or production authentication code changed.
See the evidence for run counts and sanitized initial errors.

## GJN-AUTH-005 PostgreSQL preflight

The authenticated Neon CLI matched the approved project
`crimson-night-08574717`, schema-only branch `br-crimson-art-be1p218h`
(`auth-integration-test`), and the branch-specific `gjn_auth_it` role.
The connection string obtained privately for that branch matched the pinned
direct hostname, dedicated database and role. The JDBC probe used
`sslmode=verify-full` with the existing Java trust store and ran a read-only
check for the database, role, backend TLS indicator and a single isolation
marker. The connection and query returned, but the combined proof was
inconclusive. The run stopped before creating any schemas or running Flyway.
No project resources or database records were modified. The branch was
preserved and temporary credential variables were cleared.

The nine existing scenarios, four Google scenarios and added populated V5
upgrade scenario await execution. Keep the 120-second fixture deadline for
the migration scenarios. Before another attempt, independently confirm the
expected marker and certificate-verified client TLS for the direct endpoint.
The separate offline run passed 221 Maven tests, including 87 authentication
tests, with zero failures, errors or skips. All 20 SQLite importer checks passed.
[GJN-AUTH-005 evidence](../codex-evidence/GJN-AUTH-005.md)

### Isolation diagnosis follow-up

Separate read-only probes confirmed the pinned endpoint, database,
`current_user`, `session_user` and certificate-verified JDBC connection.
The row in `pg_stat_ssl` for the current backend returned a non-null
`ssl=false`. This explains the combined preflight rejection and leaves the
required backend TLS check failed. The marker table exists and contains one
row. The independently expected UUID was unavailable in the provisioning
records, runbook and process configuration. A target-derived marker value
cannot establish the expected identity.

Keep the run blocked until both prerequisites are independently verified.
Obtain the original expected UUID from the owner through private
process-local configuration and resolve the backend TLS check for the pinned
endpoint before starting Maven with the PostgreSQL profile. This diagnosis
performed no migrations or fixture writes and left all 14 scenarios pending.
[Individual check results](../codex-evidence/GJN-AUTH-005.md#read-only-isolation-diagnosis)

### Approved Neon policy and marker rotation

The owner approved the scoped policy and a single marker rotation.
Neon documents that its proxy accepts PostgreSQL client connections and
opens a separate connection to compute. A direct endpoint selects the
non-pooled route. pgJDBC `verify-full` authenticates the TLS peer and its
hostname. PostgreSQL reports TLS on the connection its backend sees.
These facts explain why backend metadata cannot attest to the client's
TLS handshake. The observed `ssl=false` is consistent with this architecture.
The public documentation does not guarantee that flag for every Neon session
or establish the internal encryption configuration of this endpoint.
[Neon connection options](https://neon.com/docs/connect/connect-from-any-app) ·
[Neon proxy and compute](https://neon.com/docs/connect/connection-errors#couldnt-connect-to-compute-node) ·
[Neon security](https://neon.com/docs/security/security-overview) ·
[pgJDBC TLS](https://jdbc.postgresql.org/documentation/ssl/) ·
[PostgreSQL backend TLS statistics](https://www.postgresql.org/docs/current/monitoring-stats.html#MONITORING-PG-STAT-SSL-VIEW)

For the explicitly approved Neon disposable target, require authenticated
control-plane confirmation that project `crimson-night-08574717` maps branch
`br-crimson-art-be1p218h` to the pinned direct hostname
`ep-wispy-lake-be5tqix0.c-9.us-east-2.aws.neon.tech:5432`. Exclude branches
`br-rapid-resonance-be8w29w7` and `br-broad-pine-bec1uzvl` and their endpoints
before connecting. Require the exact pin, pgJDBC `sslmode=verify-full` using
the trusted Java certificate store and standard hostname verification, plus
matching `current_database()`, `current_user`, and `session_user` for
`gjn_auth_integration` and `gjn_auth_it`. Require an exact match to a
privately provisioned marker. Fail closed on unavailable or conflicting
required evidence. Record backend TLS separately as a diagnostic only for
this exact Neon path. Keep the backend TLS gate where PostgreSQL itself
terminates client TLS. Reject unsupported providers and endpoints. If
backend TLS is required for this verification, use an approved disposable
PostgreSQL instance with server-side TLS and a trusted, hostname-matching
certificate so both checks can be required.

#### Marker reprovisioning procedure

1. Reconfirm the project, branch, direct endpoint, dedicated database and
   role using authenticated Neon CLI metadata. Compare endpoint ownership with
   both excluded branches in the control plane and connect only to the pinned
   disposable endpoint with the approved TLS policy. Check the database and
   both role identities on the rotation connection. Stop if any check fails.
2. Use `%LOCALAPPDATA%\GetJobNow\auth-integration\neon-marker.uuid` outside
   Git. Before writing, verify the resolved directory is outside the repository,
   is not a reparse point, and has a restricted Windows ACL. Grant access to
   the owner or dedicated runner only, plus required OS principals. Generate a
   new UUID with the Windows CSPRNG-backed `[Guid]::NewGuid()`. Save the UUID
   alone in the private file without printing it. Stop if the path already
   exists unexpectedly. Keep the candidate file through rollback or an
   uncertain commit so its value is available for recovery.
3. Use one JDBC transaction on the verified disposable connection. Bind the
   privately stored UUID as a UUID parameter. Execute the following statements
   in order, asserting each result before continuing. The marker row is not
   exported. Roll back on any error, permission denial, unexpected row count,
   or verification mismatch. Request separate approval for any permission or
   schema change.

   ```sql
   BEGIN;
   SET LOCAL lock_timeout = '5s';
   LOCK TABLE public.gjn_auth_integration_marker IN SHARE ROW EXCLUSIVE MODE;
   SELECT count(*) = 1 FROM public.gjn_auth_integration_marker;
   UPDATE public.gjn_auth_integration_marker SET marker = ? WHERE marker <> ?;
   SELECT count(*) = 1 AND count(*) FILTER (WHERE marker = ?) = 1
     FROM public.gjn_auth_integration_marker;
   COMMIT;
   ```

   Bind the same UUID to both update parameters and to the final query.
   Require exactly one updated row and true from both queries. Commit only
   then. For an uncertain commit, reconnect read-only and verify against the
   stored value before deciding whether to retry.
4. Reconnect with the same target and TLS checks and compare the marker
   against the private file. Record only the success or failure and scope of
   the rotation. Future runs should check the file permissions, parse one UUID
   from the file with `Get-Content -Raw -LiteralPath`, and supply it as
   `GJN_IT_MARKER` to the disposable test process only. Clear that variable
   and `GJN_IT_PG_PASSWORD` in `finally`. Keep the marker out of source,
   command arguments, shell history, CI outputs and reports.

#### Focused regression cases for the proposed policy

| Case | Fixture and expected result |
| --- | --- |
| Approved Neon path | Exact CLI mapping, pin, verified client TLS, database, both roles and independent marker pass. Backend `ssl=false` is recorded separately. |
| Incorrect branch or project | Alter the authenticated metadata while keeping the hostname unchanged. Reject before JDBC. |
| Production or development endpoint | Supply each excluded endpoint and test both corresponding branch IDs. Reject before JDBC, including conflicting metadata claiming it belongs to the approved branch. |
| Incorrect database or role | Change the configured database or role, then independently vary `current_database()`, `current_user` and `session_user`. Reject every mismatch before any write. |
| Missing or incorrect marker | Exercise a missing private file, absent marker row, different UUID and multiple rows. Reject each without writing. |
| Missing TLS verification | Try absent mode, `require`, `verify-ca`, and an unapproved SSL factory or verifier. Reject before JDBC. |
| Certificate verification failure | A local TLS test peer serves an untrusted chain. Expect handshake failure and no write. |
| Hostname verification failure | A local peer uses a chain trusted by a test-process-only trust store and a certificate for a different hostname. Expect pgJDBC to reject it. |
| Unsupported provider | Present valid-looking identity or TLS metadata under an unknown provider. Reject before connecting. |
| Backend TLS enforcement | For a target that terminates TLS in PostgreSQL, reject false, missing or null backend metadata. |
| Marker write rollback | Simulate zero or multiple rows, lock timeout, and post-update mismatch. Assert no commit and preserve unrelated data. |

Use the authenticated Windows launcher from the repository root. Point it
at the existing authenticated Neon CLI and the offline Maven-cached
PostgreSQL JDBC JAR. The launcher checks the control-plane mapping before
providing the verified tuple and private credentials to the subprocesses.
The existing loopback fixture remains available for separately approved
local work. The launcher accepts only the pinned Neon disposable target.

```powershell
./tools/auth-integration/Invoke-NeonAuthIntegration.ps1 -NeonCli $neonCli -PostgresDriver $postgresDriver -Mode Test
```

Use `RotateMarker` only with explicit authorization for a single rotation.
It refuses an existing private marker file and reconnects to verify a
successful commit. The completed rotation passed the ACL check and
independent read-back. The file remains private and future runs use
`Test`.

The approved Neon run passed all mandatory isolation checks. The backend
TLS diagnostic was false. The focused policy suite passed 10 tests. The
complete PostgreSQL run on the disposable branch passed all 14 scenarios,
with zero failures, errors or skips. Fresh V1–V6 and both upgrade paths
passed, including the populated V5 preservation and constraint checks.
The fixture cleaned its generated schemas and the launcher cleared the
private process variables. The branch and private marker remain available.
Final offline verification passed 231 Maven tests, including 97
authentication tests, and all 20 importer checks.

## GJN-AUTH-006 approval checkpoint

After separate approval, use the existing pinned disposable Neon launcher
in `Test` mode and the existing private marker. The fixture uses generated
schemas only. Collect the count and outcome of all 18 scenarios and verify
schema cleanup. Preserve the 120-second populated V1 upgrade deadline. Verify the
fresh V1–V7 result and the populated V1 and V5 upgrades, including the
additional V6-to-V7 step. Verify the four added cases for concurrent
promotion, revocation and audit consistency, failed-audit rollback,
Google identity preservation and eligibility, and public projection of
stored data. Promotion in these cases targets synthetic accounts created
inside the fixture schemas.

The initial owner-approved verification executed 18 cases, with 17 passes
and one timeout error in the three-stage populated V5 upgrade. All four
new authorization cases passed. The timed-out case took 140 seconds with
interrupted teardown, including 51 seconds at initial pool startup. Its
fixture deadline is now 180 seconds. Under the existing preflight, a
separate exact-schema cleanup confirmed the interrupted schema was gone
before retrying that single case. All previous assertions were preserved.
The first focused rerun hit PostgreSQL connection reset `08006` at V7.
The second focused rerun passed and completed normal teardown. All 18
distinct scenarios passed across the full and focused runs. Published
migrations were unchanged. See the evidence for the separate counts.
[AUTH-006 verification evidence](../codex-evidence/GJN-AUTH-006.md#owner-approved-postgresql-verification)

## Phase 3 certificate approval

HTTPS preflight served the local harness using a process-local CA.
Actual browser acceptance and live Gmail delivery are pending. No CA was
imported and no OTP was sent. Before continuing, verify the leaf certificate
for localhost, protect the private key, and request separate approval for
the exact CA SHA-256 fingerprint. A certificate from an earlier run may
have expired.

After approval and fingerprint verification, import only the approved public
certificate with Import-Certificate -FilePath $cert -CertStoreLocation
Cert:\CurrentUser\Root. Save its Windows thumbprint for exact removal after
acceptance. Stop Caddy and the disposable backend, remove that specific trust
entry, confirm removal, clear process credentials and remove temporary
private material. Keep the disposable Neon branch for the next acceptance
run. Production remains fail-closed and its Neon Protected flag is off.

### GJN-AUTH-007 password recovery

The normal offline Maven build compiles these disposable PostgreSQL
scenarios without running them. The existing guarded integration launcher
and private marker remain the owner-approved path for a subsequent run.

| Prepared scenario | Assertions |
| --- | --- |
| Fresh V8 and populated V7 upgrade | V8 creates empty recovery storage while preserving the legacy job, user and identity. |
| Concurrent issuance, resend, OTP verification and reset | One challenge per issuance, old code and wrong browser rejected, persisted failed guess, one authorization and one password update. |
| Reset versus old-password login | No surviving old-password session, new password accepted for original account. |
| Reset versus refresh rotation | No surviving family or descendant token, current-session validation denies use. |
| Administrator audit rollback and identity retention | A rejected audit insert rolls back password, proof and session changes. Retry preserves Google link and admin role. |
| Eligibility and expiry | Pending, disabled, unknown and Google-only accounts receive no reset challenge. Expired OTP and authorization and mid-flow disablement deny completion. |
| Persistent rate limits | Per-challenge attempt exhaustion, account counter across replacements, per-IP cap, rolling delivery limit and expiry. |


#### Owner-approved execution on 1 December 2026

The initial run passed isolation preflight and executed all 24 scenarios.
It passed 16, with zero assertion failures, eight errors, and zero skips.
Connection interruption affected seven cases. The 60-second quota case
timed out and reported 99 seconds of elapsed runtime. A read-only check
confirmed teardown left zero generated fixture schemas.

The focused run passed all nine cases with zero failures, errors, or skips.
The eight affected cases passed, including administrator audit rollback
and cumulative quotas. The fresh migration case also passed its added
V8 catalog checks for validated constraints, foreign keys, and named
indexes. The quota fixture uses a 120-second deadline based on the initial
run. The populated migration test retains its 180-second deadline.
All 24 distinct scenarios passed across the two executions. Final
read-only inventory found zero generated fixture schemas. The launcher
cleared process-local credentials, and the private marker remains in use.

[Execution and security review evidence](../codex-evidence/GJN-AUTH-007.md#owner-approved-neon-verification)

# GJN-AUTH-009 · Production candidate authentication readiness

Candidates can use the existing registration, verification, session, Google, and recovery contracts once operators deliberately activate the candidate gate. The owner selected an independent GitHub Actions workflow and On Commit Render deployment. Deployment and activation remain separate.

| Role | Acceptance criterion | Evidence |
| --- | --- | --- |
| Candidate | Registration and account recovery retain browser proof, OTP policy and password handling. Login and refresh retain the established session lifetimes and CSRF contract. | Existing authentication regression suite and [API contract](../04-build/frontend-backend-integration-contract.md). |
| Administrator | Production cannot issue or accept administrator sessions or serve administrator endpoints. The existing owner CLI remains unchanged. | Role checks at login, session creation, refresh and bearer lookup. Production security tests check administrator bearer denial. |
| Owner and operator | Health-only by default. Deliberate activation requires valid provider and key configuration. Existing PostgreSQL TLS, schema validation, and disabled Flyway remain in effect. | Disabled and enabled production profiles exercised with mock services. No live provider calls or database changes. |
| Frontend developer | Same-origin HTTPS requests preserve cookies, CSRF, errors and browser origin through the future proxy. | [Integration contract](../04-build/frontend-backend-integration-contract.md). Deployed browser acceptance is pending. |

## Activation checklist

1. Separately approve applying the isolated-verified [candidate permission script](../../tools/auth-integration/production-candidate-permissions.sql) to the production runtime role. Reconnect the service after the database-scoped transaction default changes. Verify the effective grants, write default, and denied job and administrative access on the approved target. No sequence, schema ownership, or migration privileges are required. Row-locking queries use the existing write grants. The database role can still insert the role column because the registration SQL supplies `CANDIDATE` explicitly. The runtime must never receive permission to update that column.
2. Use the ignored `.env.production` file as an import source for the production service. Substitute missing owner-managed values privately. Keep the three existing database settings and any valid production secrets when importing the applicable authentication settings. Leave the activation flags false during deployment.
3. Revoke or rotate exposed Gmail OAuth credentials, verify the sender, and configure the separate Google Sign-In client ID and browser origin before enabling Google. Do not reuse development provider credentials.
4. In GJN-UI-002 verify same-origin HTTPS through Vercel and Render, including forwarding of the genuine browser Origin, untouched individual cookie headers, CSRF, API errors, refresh replay, logout, and Google nonce and account linking. Forwarded headers remain disabled in Spring. The rate limiter uses the immediate peer address. Verify the effect of shared ingress addresses and configure approved edge abuse controls before public activation. Do not use caller-supplied forwarded IP headers.
5. Establish expired-record retention and a bounded cleanup procedure for verification, recovery, throttle and session tables. Exercise it through a separate maintenance identity. Preserve refresh replay evidence through the session lifetime and keep account and audit retention under owner policy.
6. Approve candidate activation and bounded acceptance with owner-controlled test accounts. Keep administrator access gated pending MFA and administrator recovery. Verify health, registration, login, refresh and logout, and the enabled providers. No real mail or production database operations were performed during local development.

## Environment and resource limits

| Settings | Required when | Readiness |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Hosted backend | Keep existing production settings. The private import template identifies the missing URL and password. |
| `GJN_AUTH_PRODUCTION_CANDIDATE_ENABLED`, `GJN_AUTH_PRODUCTION_BROWSER_ORIGIN` | Candidate activation | False in the local files. Configure the final HTTPS browser origin. |
| `GJN_AUTH_JWT_SIGNING_KEY`, `GJN_AUTH_OTP_HMAC_KEY`, `GJN_AUTH_JWT_ISSUER` | Candidate activation | Distinct generated local keys where missing. Verify issuer and keep existing valid production keys. |
| `GJN_AUTH_OTP_DELIVERY_ENABLED`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_REFRESH_TOKEN` | Candidate activation | Disabled in the import template. Rotated Gmail credentials required. |
| `GOOGLE_SIGN_IN_ENABLED`, `GOOGLE_SIGN_IN_CLIENT_ID` | Google Sign-In and linking | Disabled in the import template. Supply a separate web client ID. |

Production bounds concurrent Argon2id operations to two per backend instance. The configured Argon2 memory cost totals about 38 MiB at that concurrency, before JVM and provider overhead. Excess work receives a generic 503. The container heap cap is 192 MiB and Hikari holds up to four connections. Existing Google key retrieval has bounded connect and read timeouts. Gmail delivery uses a bounded executor queue. Render Free cold start, Gmail behavior, effective client-IP sharing and sustained memory were not measured in this milestone.

## Verification and publication

Codex manually applied the implementation, defensive security review, offline QA, evidence, PostgreSQL integration, and Git publication skills. The first full offline Maven run executed 352 tests and found one Google linking test fixture missing the newly bound role. The fixture was corrected. The owner subsequently approved the pinned Neon authentication integration branch and authorized normal publication after isolated verification.

Cached Maven 3.10.1 ran offline `verify` on Java 25.0.4.1 with a fresh JaCoCo execution file. All 352 tests passed with zero failures, errors, or skips. Coverage was 95.80% line (2,051/2,141) and 88.86% branch (1,117/1,257). The repackaged JAR contained all ten migrations and Java 17 bytecode. It contained zero matching environment file or private evidence paths. Git ignore, Docker exclusion, whitespace and credential-pattern checks passed.

The authenticated Neon launcher verified the approved branch and excluded targets, direct endpoint, JDBC certificate and hostname, both role identities, and the privately provisioned marker. The backend TLS flag was false under the documented diagnostic-only exception for this pinned connection. PostgreSQL 18.7 applied V1–V10 to generated schemas. Maven ran six focused integration tests with zero failures, errors, or skips. The restricted login exercised all eight candidate tables, changed from read-only to writable on a fresh connection using the same database-scoped setting as the production script, and passed seven denial checks covering job and audit reads, Flyway history, role changes, user deletion, and schema object creation. Existing service tests also passed for duplicate registration, concurrent verification, refresh replay, Google linking, and recovery. The temporary login and both schemas were removed, and the independent final inventory reported zero generated schemas.

Owner approval covers normal publication to backend main and resulting automatic deployment with the candidate gate disabled. Production grants, provider credentials, deployed-browser acceptance and candidate activation remain separate. Production and development databases were untouched by verification.

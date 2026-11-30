# GJN-AUTH-004 — JWT authentication and refresh management

## Repository and scope

The starting point was Spring Boot 4.2.0, Spring Security Crypto 7.2.0,
Java release 17, migration V4 and 178 passing tests in the prior milestone.
The repository had development-only registration, Argon2id and an
HMAC-protected OTP with a browser-bound activation attempt. Authentication
controllers used the shared ProblemDetail handler. No existing web security
chain or login path was present. No applicable AGENTS.md was found.
Existing index and working-tree changes were retained. The owner approved
Maven dependency resolution for the missing Security Config, Web, resource
server and JOSE modules. Verification then used offline Maven.

## Implementation decisions

- The JWT module is opt-in under development with registration and JWT flags.
  Its filter chain is explicitly registered before MVC, uses no servlet
  session, and offers no generated user, Basic authentication or HTML login.
  The fallback chain exposes only health in production. Raw job reads,
  job writes and application email require a separate development opt-in.
  The public-safe job response and role-protected operations remain future
  work.
- Login accepts email and password. It uses normalized-account and IP admission,
  checks Argon2id against active, verified local accounts, and performs dummy
  Argon2id verification for missing or ineligible hashes. Bad credentials and
  address throttling use generic `401 invalid_credentials`. IP exhaustion
  gives `429` with conservative Retry-After.
- Nimbus signs and validates HS256 with a separate externally supplied Base64
  key. The decoder pins the algorithm and checks issuer, audience, required
  identifiers and timestamps. No role claim is issued. `GET /api/auth/me`
  checks `sub` and `sid` against the current user and live family. Revocation
  applies on the next protected request. A storage failure denies access
  without exposing backend details.
- V5 adds refresh sessions and tokens. The raw token has 256 bits of entropy.
  Store the digest only. The family row lock is followed by a credential
  re-read at READ COMMITTED. A successful rotation consumes the old token,
  inserts and links a replacement, and updates activity in one transaction.
  Replay revokes the whole family before the caller returns `401`. The
  absolute seven-day deadline is fixed. The 24-hour default inactivity
  window moves only on successful refresh. Logout revokes the family and
  clears the cookie. The database design documents bounded cleanup after
  absolute expiry.
- The Secure HttpOnly Strict `__Host-gjn-refresh` cookie is independent
  of the registration cookie and grants no access without the CSRF exchange.
  Login, refresh and logout require the masked token from `GET /api/auth/csrf`
  in `X-CSRF-TOKEN`. A separate Secure HttpOnly Strict cookie carries the
  repository state. Login and logout clear the CSRF cookie. The frontend
  must bootstrap again after either. CORS admits same-origin requests only.
  Keep the access token in frontend memory and coordinate refresh across tabs.
- Registration binding and the original-password experience remain in place.
  Verification still consumes the challenge and activates the account without
  issuing JWTs. Unsolicited pending attempts can temporarily delay recovery
  under the existing issuance budget. Browser proof still requires the same
  HTTPS origin and original cookie. No new registration security behavior
  was introduced.

[Architecture, endpoint policy and key rotation](../03-design/authentication-architecture.md) · [Schema and transaction design](../03-design/authentication-database-design.md)

## Verification

| Check | Result |
| --- | --- |
| Offline Maven clean verify | 200 passed, including 66 auth tests. Zero failures, errors or skips. |
| SQLite importer regression | All 20 checks passed. |
| JaCoCo overall | 95.83% line (1104/1152), 90.48% branch (523/578). |
| JaCoCo auth | 96.35% line (581/603), 90.60% branch (241/266). |
| Java | Temurin 25.0.4.1 runtime. Main and test compilation targeted Java 17. No Java 17 runtime run. |
| Spring Boot JAR | Verified V5, security and session classes, JOSE and resource-server libraries, and environment placeholders. No embedded auth keys, key files, or private REST fixtures found. |
| Whitespace | Git whitespace and new-file whitespace scans passed. |

## Pending integration and next milestone

No PostgreSQL or container runtime was found. The SQL-path tests use mocked
rows, locks and transaction manager behavior. They do not verify PostgreSQL
locking, DDL, rollback or constraints. The embedded servlet test verifies
the security filter wiring without a database.

With a disposable PostgreSQL instance, verify V1–V5 over both new and populated
schemas and confirm runtime role and session queries. Run same-origin TLS
fixtures with an activated fictional account and verify CSRF bootstrap,
invalid credentials, cookie attributes, rotate, replay, logout and `/me`.
Race concurrent refresh calls against the same live token and confirm one
descendant followed by family revocation when the spent token is observed.
Check the revocation transaction commits before `401` and a second session
for the same user stays active. Verify expiry, retention cleanup and
signing-key rotation in the same isolated environment.

Recommend closing PostgreSQL and browser integration gaps in the next
approved milestone, then completing the public-safe job projection and
authorization for job writes and candidate delivery. Before public release,
add an approved family cleanup procedure, admin MFA and deployment-specific
abuse controls. This slice does not provide global logout or key overlap.

No live Gmail, OAuth, Neon, production data, deployment or Git staging,
commits or pushes were used. Further implementation awaits owner approval.

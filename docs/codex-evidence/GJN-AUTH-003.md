# GJN-AUTH-003 — Email OTP verification and account activation

The original implementation and results below are historical. The owner-approved
30 November 2026 correction is recorded at the end of this milestone.

## Starting point

GJN-AUTH-002 created pending candidates with Argon2id hashes and an HMAC-protected six-digit challenge. The original challenge API returned an internal code, resolved the current challenge by account and purpose, and had no delivery, resend or activation route. V2 already had UUIDs, timestamps, attempt limits, invalidation and a unique open challenge per account and purpose. The production profile disables startup Flyway. Existing Gmail application mail used trusted HTTPS, authorized sender credentials, and no Gmail request retries. The AUTH-002 files were already staged at the start of this milestone. The work here preserves that index state and leaves the AUTH-001 and AUTH-002 evidence intact.

## Implementation and transaction boundaries

- Registration still atomically inserts a pending candidate and first challenge. Repeating registration leaves credentials and challenge state intact. Registration and resend return generic `202` responses even when new delivery is suppressed, disabled or fails.
- `POST /api/auth/resend-otp` takes `email`. An eligible candidate row is locked before checking the cooldown and rolling delivery history. Only a successful replacement invalidates prior proof and queues delivery. Delivery history includes attempted issuance even if Gmail delivery fails. Unknown, active and disabled accounts use the same response.
- `POST /api/auth/verify-email` takes `email`, `challengeId`, `otp` and a different `password`. The emailed UUID binds the attempt. It must accompany that challenge's six-digit code. Verification locks the pending candidate row, checks HMAC, expiry and attempts, consumes proof, and activates the account with the fresh Argon2id hash and UTC verification time. The role is unchanged. Wrong-code attempt increments commit before the controller maps a generic error. If proof is valid but the password matches the pending hash, the transaction rolls back consumption and requires a different password. This stops a registration using someone else's email from activating the attacker's chosen credential. No JWT or session is issued.
- The post-commit callback submits to a bounded process-local queue. Gmail network work starts after commit and does not hold database locks. Transactional MIME is isolated from application email composition and reuses the authorized Gmail client factory. The message has one candidate recipient, a plain-text and escaped HTML alternative, an inline local logo, and the configured validity. No delivery success is implied by the HTTP response. No retries follow an ambiguous provider failure. Warn logs omit recipient, proof, credentials and provider payload. A crash or queue saturation can lose work. Resend after cooldown recovers without storing plaintext OTPs in an outbox.
- V3 adds atomic HMAC-keyed admission counters and a delivery history index. One IP bucket limits combined valid requests. An address/action bucket applies even for unknown addresses, and a verification bucket survives resends. Issuance checks five per rolling hour and 60-second minimum cooldown by default. Five-minute expiry and five attempts remain configurable. IP rate limiting returns `429` with a conservative `Retry-After: 3600`. Generic invalid verification is `400` and temporary processing errors are `503`. V1 and V2 are unchanged.

[Architecture and contracts](../03-design/authentication-architecture.md) · [Database design](../03-design/authentication-database-design.md) · [Offline email preview](../previews/verification-email-preview.html)

## Offline verification

| Check | Result |
| --- | --- |
| Offline Maven clean verify | Passed. 173 tests, 0 failures, 0 errors, 0 skips. 39 auth tests, including 17 added for this milestone. |
| SQLite importer regression | Passed 20 checks (6 transaction/lock, 7 snapshot, 7 destination). |
| Overall JaCoCo | 95.49% line (805/843), 90.97% branch (413/454). |
| Auth JaCoCo | 95.92% line (282/294), 92.25% branch (131/142). |
| Java | Temurin 25.0.4.1 runtime. Main and tests compiled for Java 17. Packaged controller class major version 61. No Java 17 runtime run. |
| Spring Boot JAR | Verified V1–V3, auth bytecode, the placeholder email template, local CID logo, environment key reference and default-off delivery. Inspected for env, private/test fixtures, credential files and the synthetic OTP. The JAR was not started. |
| Whitespace and preview | Git whitespace checks and new-file whitespace scan passed. Preview checked for the fictional code, local logo, and completed placeholders. |

## Pending checks and manual acceptance

No local PostgreSQL or container runtime was found. Mock tests exercise account eligibility, stale and wrong proof, repeated verification, resend decisions, SQL parameters and transaction callback behavior. They do not establish PostgreSQL lock, atomic upsert, or isolation semantics. The importer regression is independent of auth and does not validate the PostgreSQL migration.

On a disposable PostgreSQL instance, apply V2 and V3 over both empty and populated V1 schemas. Confirm existing rows survive and verify row locking with parallel registration, verification and resend requests. Check that wrong-proof counters survive HTTP errors, valid proof cannot be consumed twice, password-reuse rejection rolls back consumption, and new issuance keeps cumulative limits. Confirm that delivery is never scheduled on rollback. With a controlled capture transport, follow the REST fixtures through activation, delayed earlier email, cooldown, provider failure and resend. Once approved, test Gmail acceptance with owner-controlled inboxes and check display and MIME on desktop and mobile. These live checks have not been run.

Keep the flow development-only with separate registration and delivery switches. A PostgreSQL retention/cleanup runbook and distributed ingress controls remain launch work. Live Gmail, OAuth access, Neon, production migrations, JWT issuance, Google Sign-In, password reset, admin provisioning and deployment were outside approval. No credentials or staged files were changed by this milestone. Wait for separate approval before live integration and GJN-AUTH-004.

## Owner-approved verification correction (30 November 2026)

Verification accepts email and a six-digit OTP. The frontend can retain the
email and only ask the candidate for the OTP. A host-only Secure HttpOnly
SameSite=Strict cookie automatically supplies a 256-bit random registration
secret over same-origin HTTPS. The keyed, account-bound digest and 30-minute
server expiry are stored together with the current challenge UUID. The response
body and email contain no browser secret. Register retains generic response and
cookie semantics. Resend requires the matching unexpired cookie and keeps the
registration password and browser expiry while rotating the OTP.

Verification consumes the current challenge and activates the pending candidate
in one transaction, preserving the original Argon2id hash and clearing browser
proof. An unsolicited OTP cannot activate an unrelated password from the
recipient's browser. Recovery is a new registration in that browser after
cooldown. A successful replacement invalidates the former pending credentials,
OTP and browser binding together. Active or disabled accounts remain ineligible.
Recovery shares the existing delivery budget, so repeated attempted
registrations can temporarily delay signup. A candidate who loses the cookie,
reaches the browser deadline, or changes browser must register again. The email
template and post-commit Gmail path are preserved. The displayed reference is
informational. JWT issuance remains out of scope.

V4 adds the attempt columns without changing V1–V3. AUTH-004 refresh schema
planning moves to V5. PostgreSQL transaction locking, migration and live Gmail
delivery remain unverified. The offline tests cover missing, wrong and expired
browser proof, recovery replacing pending credentials, cooldown suppression,
resend retaining its binding, and activation without password writes.

| Verification | Result |
| --- | --- |
| Offline Maven clean verify | 178 passed, including 44 auth tests. Zero failures, errors or skips. |
| SQLite importer regression | All 20 checks passed. |
| JaCoCo overall | 95.56% line (840/879), 90.76% branch (432/476). |
| JaCoCo auth | 96.06% line (317/330), 91.46% branch (150/164). |
| Java and packaging | Temurin 25.0.4.1 runtime, Java 17 compilation target. Verified V4, the verification DTO, existing email template and default-off live delivery in the packaged JAR. |
| Whitespace | Git whitespace checks and new-file whitespace scan passed. |

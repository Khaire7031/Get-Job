# Password recovery

Recovery is available through the opt-in development JWT security chain.
Each POST accepts only JSON fields listed below and requires the CSRF cookie
and X-CSRF-TOKEN from GET /api/auth/csrf on the same HTTPS origin. The
existing origin and CORS policy applies. Production continues to serve
public health checks only.

| Endpoint | JSON | Success | Proof and effects |
| --- | --- | --- | --- |
| POST /api/auth/forgot-password | email | 202 | Establishes or reuses the reset browser cookie and schedules a possible OTP. |
| POST /api/auth/resend-reset-otp | email | 202 | The initiating browser may replace an unverified, unexpired OTP after the cooldown. |
| POST /api/auth/verify-reset-otp | email, otp | 200 | The same browser submits six digits and receives a dedicated reset authorization cookie. |
| POST /api/auth/reset-password | newPassword | 200 | Both cookies are required. Consumes the authorization, resets the password, clears both cookies, and asks the user to sign in again. |

Malformed input returns 400. Missing, stale, invalid, or exhausted recovery
proof returns 401 from verify or reset. Password policy violations and reuse
return 400. CSRF failures return 403. Recovery success responses have
Cache-Control no-store. Verification and completion issue no authentication
tokens or sessions.

### Eligibility and delivery

Eligible accounts are active, email-verified candidates with a password.
Google-only users continue to sign in with Google. Administrators with a
password are eligible only when explicitly enabled in development by
GJN_AUTH_ADMIN_PASSWORD_RECOVERY_ENABLED. It defaults to false. Production
administrator recovery requires owner approval of a stronger recovery and
MFA policy because email alone provides insufficient assurance.

Both delivery endpoints return the same 202 regardless of eligibility,
cooldown, quota, queue pressure, or delivery. The HTTP request admits
work through the persistent IP and normalized-email counters and queues a
bounded task. That task looks up the account and locks its user row before
changing challenges. Gmail work goes to the existing separate executor only
after the database transaction commits. Queued requests and mail delivery
are best effort. Clients can retry within the cooldown and quota rules
after process interruption or delivery failure. A 202 response does not
confirm delivery.

The recovery email uses the authorized Gmail API sender and the account's
registered address. The MIME message contains plain text and HTML with an
inline branded logo and actual configured code lifetime. It has no CC, BCC,
or file attachment. Live OTP email delivery stays off by default.
See the [offline email preview](../previews/password-reset-email-preview.html).

### Proof lifecycle

The host-only Secure, HttpOnly, SameSite=Strict browser cookie contains a
256-bit random secret. The server stores an account-scoped keyed digest.
Submit the initial request once and retain its cookie before continuing.
A user has one active recovery attempt. Other browsers cannot replace it
until expiry. If a browser loses its cookie or the OTP expires, it can
start again after the active attempt expires. Recovery uses the keyed OTP
digest bound to the challenge UUID, user UUID and PASSWORD_RESET purpose.
The attempt references that challenge. OTPs expire after 10 minutes by
default. Resend invalidates the preceding challenge and generates a
different code. Repeating forgot-password during an active attempt has
no issuance effect.

A successful verification consumes the OTP and stores a keyed digest of a
fresh 256-bit opaque authorization. The authorization replaces the OTP
deadline with a five-minute deadline by default and is delivered only in a
Secure, HttpOnly, SameSite=Strict cookie scoped to /api/auth/reset-password.
The server requires the same browser cookie and reads neither proof from
the URL. Successful password reset deletes the attempt, making the
authorization single-use. Start again after expiry or proof loss.

Defaults include a 60-second cooldown, up to five deliveries per rolling
hour, five guesses per challenge, 20 requests per normalized email per
action window and 60 requests per IP per window. The persistent email
verification counter is shared across browsers and challenge replacements.
Delivery counts are based on issued challenges over a true rolling hour.
Persistent request counters use a one-hour window anchored at first use
and can suppress issuance or verification independently. A failed guess
returns normally from the transaction so its increment commits before
HTTP error handling.

### Transaction and concurrency

Recovery uses a PostgreSQL user row lock under READ COMMITTED. Every
issuance, verification, and reset rechecks eligibility and current proof
while holding that lock. A reset attempt lookup is re-read after waiting
for the lock. Concurrent reset and verify requests cannot consume the
same proof twice.

Reset changes only the password hash and update time in the user row.
It uses the shared password validation and Argon2id encoder, rejects the
current password, invalidates leftover recovery proofs, revokes all
refresh sessions and their tokens, and writes an administrator audit row
if applicable. A failure in any write rolls back the operation. Account
UUID, email, verification, role, Google links, and candidate data are preserved.

Password login checks the hash a second time while taking a share lock on
the user row. A login that wins the race creates a session included in the
later reset revocation. Otherwise a login that checked the old hash fails
its guarded lookup. Refresh locks the session row. Reset waits for existing
rotations to commit before taking the snapshot for its refresh-token
revocation statement. Existing JWTs fail the current-session check after
reset commits, including tokens minted by a racing refresh. Requests that
already passed authentication may finish.

### Storage and retention

Flyway V8 adds password_reset_attempts and password_reset_audit. Expired
attempts are replaced on the next eligible request. An operator can purge
expired attempts and historical challenges under the existing retention
process. Preserve reset challenge history for at least the rolling delivery
window and the configured cooldown. Retain audit rows under the security
audit retention policy. No scheduled cleanup was introduced with this
milestone.

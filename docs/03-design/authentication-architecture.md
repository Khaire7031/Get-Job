# Get Job Now authentication architecture

The owner approved JWT in GJN-AUTH-002. GJN-AUTH-003 defines the registration
contract, and GJN-AUTH-004 adds development-only JWT login, refresh, logout
and current-user lookup. [Database design](authentication-database-design.md) · [Original assessment](../codex-evidence/GJN-AUTH-001.md)

## Google Sign-In and account linking

Google Identity Services supplies a signed ID credential to the browser.
Spring Security's separate Nimbus decoder verifies RS256 against Google's HTTPS
key set. The backend checks issuer, sole client audience, authorized party if
present, expiry, issue time, nonce, subject and verified email claims. Google's
subject identifies the linked account. A change in Google email or name never
rewrites the local profile or transfers ownership.

The API issues one-use nonces bound to a secure browser cookie and an operation.
Linking also binds the attempt to the authenticated account and requires the
current password at completion. HTTPS, same-origin requests, cookie-backed CSRF
and persistent IP, password and mailbox throttles protect the endpoints.
Third-party addresses outside Google's authority need a fresh mailbox OTP for
creation or linking. Previously linked subjects use their existing identity
and account status for returning sign-in.

Active password accounts require explicit linking. For a pending candidate with
verified Google mailbox ownership, the account update clears the pending
password and registration binding and invalidates its open OTP within the
account and identity transaction. New and converted Google candidates have a
null password hash. A missing or invalid Google display name blocks account
creation. Returning candidates keep their existing name.

Google sign-in issues the existing JWT and rotating refresh cookie. The
feature requires the registration, JWT and Google flags in development, and
production keeps its health-only gate.
[Google setup and browser contract](../setup/google-sign-in-setup.md)

## Decision and rationale

GJN-AUTH-001 recommended server-side browser sessions because a single backend and browser frontend benefit from simpler revocation and fewer credential types. The owner explicitly chose JWT together with email/password and Google Sign-In, a seven-day refresh session and password recovery. The resulting design uses signed, short-lived access credentials with server-side refresh state. Independent access-token verification can support future API consumers. Signing key management, refresh rotation and revocation checks add operational work. The owner supplied the decision and product requirements. Additional motivations were not recorded. Spring Session JDBC is outside the approved design.

Guests have no persisted role. Candidates can register and submit applications with their verified account identity. Owner-provisioned administrators can create and inspect jobs. Production MFA and stronger step-up remain future considerations. There is no public administrator or recruiter registration.

## Approved defaults

| Setting | Default | Delivery |
| --- | --- | --- |
| JWT access lifetime | 15 minutes | Implemented in development |
| Absolute refresh session lifetime | 7 days | Implemented in development |
| Refresh inactivity timeout | 24 hours | Implemented in development |
| Registration OTP lifetime | 5 minutes | Configurable via `GJN_AUTH_VERIFICATION_OTP_TTL` |
| Password reset OTP lifetime | 10 minutes | Configurable via `GJN_AUTH_RESET_OTP_TTL`, foundation only |
| OTP verification attempts | 5 | Configurable via `GJN_AUTH_OTP_MAX_ATTEMPTS` |
| OTP resend cooldown | 60 seconds | GJN_AUTH_OTP_RESEND_COOLDOWN |
| Minimum password length | 12 Unicode code points | Configurable via `GJN_AUTH_MIN_PASSWORD_LENGTH` with a floor of 12 |
| Registration and verification endpoints | Off | Development profile plus `GJN_AUTH_REGISTRATION_ENABLED=true` |

Bind future lifetimes and cooldowns to validated deployment settings when those features land.

## Access and refresh flow

GJN-AUTH-004 uses Nimbus JOSE through Spring Security's JWT resource server.
This application both signs and verifies HS256 tokens. Configure a Base64 key
with at least 32 independently generated random bytes using
`GJN_AUTH_JWT_SIGNING_KEY`. Startup rejects reuse of the OTP key. Configure an
issuer and audience per environment with `GJN_AUTH_JWT_ISSUER` and
`GJN_AUTH_JWT_AUDIENCE`. JWTs require `sub`, `iss`, `aud`, `iat`, `exp`, `jti`
and `sid`. They carry no role. Login and refresh return the access token, type
and expiry alongside the safe user DTO. Keep the access token in React memory
and send it as a bearer header only on protected calls. [Spring Security Nimbus encoder](https://docs.spring.io/spring-security/reference/api/java/org/springframework/security/oauth2/jwt/NimbusJwtEncoder.html)

The current single-key rotation procedure is a coordinated deployment of a
new key on all instances. Prior access tokens immediately fail verification.
Valid sessions can refresh with the new key. An emergency involving more than
the signing key may also require independently revoking session families.
If future services verify tokens independently, use asymmetric keys with
key IDs and an overlapping verification window.

Login uses normalized mailbox lookup and Argon2id. Only active verified
accounts with a local password can sign in. Wrong, unknown, pending,
disabled and Google-only credentials get the same denial, and unavailable
hashes take the dummy Argon2id path. Persistent IP and normalized account
admission reuse the registration limits. The access lifetime defaults to
15 minutes. Every authenticated `/me` request validates the signature and
joining user/session state. Token revocation is therefore effective on the
next protected request despite any remaining signature validity. Role comes
from the current user row. AUTH-006 uses the same check for admin job and
candidate application routes.

The opaque refresh token contains 256 random bits. Its digest is the only
stored token value. The host-only `__Host-gjn-refresh` cookie has Secure,
HttpOnly, SameSite=Strict and Path=/, as required by the browser's __Host prefix.
Only refresh and logout consume it. The cookie lifetime is the earlier of
the inactivity or absolute deadline. Login initializes both. Only a
successful refresh counts as subsequent activity, so reads cause no
database write. Refresh rotates the credential, and its seven-day absolute
deadline is fixed. A consumed token presented again revokes its entire
live family. The transaction commits revocation before the controller
returns 401. A second simultaneous refresh revokes the family under this
strict replay policy. Coordinate single-flight refresh across tabs and
re-login after ambiguous network outcomes. Logout revokes the family using
the cookie and clears it. [RFC 9700 refresh rotation](https://datatracker.ietf.org/doc/html/rfc9700#section-4.14)

### Browser CSRF and CORS

Use a trusted HTTPS local reverse proxy or a locally trusted TLS certificate.
Serve the SPA and API on one origin. The explicit CORS policy has no
cross-origin allowlist. Before login, refresh or logout, fetch
`GET /api/auth/csrf`, keep the returned masked token in memory and send it
in `X-CSRF-TOKEN`. The host-only Secure HttpOnly CSRF cookie travels
automatically. Fetch a fresh bootstrap after login and logout, which clear
the CSRF cookie. Refresh keeps it. Registration remains same-origin JSON
with its Strict browser-binding cookie, and it creates no auth session.
The fallback chain has no cookie authentication. The JWT chain enforces CSRF
on its unsafe methods. [Spring Security CSRF guidance](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html)

## Candidate registration and verification

All three routes are opt-in development routes. Live delivery uses a separate, default-off switch.

| Route | JSON body | Response |
| --- | --- | --- |
| `POST /api/auth/register` | `fullName`, `email`, `password` | Generic `202` for new or duplicate submissions. Account creation fixes `CANDIDATE` and `PENDING_VERIFICATION`. |
| `POST /api/auth/resend-otp` | `email` | Generic `202` whether eligible, missing, active, disabled, or limited by the per-address policy. |
| `POST /api/auth/verify-email` | `email` and six-digit string `otp`. Frontend retains email and browser sends the registration cookie. | `204` on activation, clearing the registration cookie, with no JWT or session. Missing browser proof and invalid OTP state return `400 invalid_verification`. |

The original email spelling is used for delivery. Address lookup trims outer whitespace and folds ASCII case without removing dots or plus tags. The name is limited to 120 code points. Passwords are 12–128 code points by default, up to 512 UTF-8 bytes. Argon2id uses a versioned Spring Security encoder ID, 19 MiB memory, two iterations, one lane and per-password salts. [Spring Security password storage](https://docs.spring.io/spring-security/reference/features/authentication/password-storage.html)

Registration supplies a 256-bit random browser secret through a host-only
`__Host-gjn-registration` cookie with Secure, HttpOnly, SameSite=Strict and Path=/.
A client with an existing valid-format browser cookie retains it. Generic
registration responses use the same cookie behavior regardless of account
eligibility. Use same-origin HTTPS. The client keeps the submitted email in
registration state so the candidate only enters the OTP.

Store a domain-separated, account-bound HMAC of the browser secret, the
current challenge UUID and a fixed 30-minute expiry. The server deadline is
authoritative even if the browser receives the cookie again. Verify and resend
lock the pending account and require the current browser binding. Verify then
consumes the active OTP and activates the account with its existing Argon2id
hash in the same transaction. Wrong OTP attempts commit before HTTP error
mapping. The existing email reference is informational.

A repeat submission in the bound browser preserves the pending password. A
different browser can submit a new registration after cooldown and within
the same rolling issuance limit. This replaces only pending candidate
details, the password hash, browser binding and challenge in one transaction.
Previous browser proof no longer works for that account. The mailbox owner
must enter the latest OTP in the browser that initiated their own registration.
Email and OTP alone cannot activate an unrelated pending password. A lost or
expired browser cookie requires registering again. Active and disabled
accounts cannot be changed by this flow. Repeated pending takeovers can delay
signup subject to rate limits, and phishing that obtains both proofs remains
outside this binding guarantee.

Resend preserves the bound password and browser expiry and rotates only the
challenge. A delayed email may show an expired or superseded code. The OTP
defaults are five minutes and five attempts per challenge.

A rolling hour allows five delivery requests per address, and a resend cooldown starts at 60 seconds. Suppression leaves existing challenges intact. Persistent admission also limits an IP to 60 combined requests and an address to 20 per action per hour, including unknown addresses. The shared verification bucket survives resend. IP exhaustion returns `429 rate_limited` and a conservative `Retry-After: 3600`. Other errors use the existing problem format, including `invalid_request`, `invalid_otp_format`, `invalid_email`, `invalid_password` and `registration_unavailable`. Use trusted network ingress if a proxy supplies the servlet's remote address.

A bounded in-memory queue schedules approved Gmail delivery after commit. This keeps network calls outside the transaction and the response independent of Gmail acceptance. Queue rejection, process loss and ambiguous Gmail errors can lose a message. No automatic retry. Resend after cooldown is the recovery path. A durable outbox would require short-lived encrypted OTP payloads and a key-management design. The current implementation puts no plaintext OTP in durable storage.

## Google identity and password recovery

Future Google Sign-In uses a separately configured client. Verify Google issuer, intended client audience, signature and expiry, and the nonce when applicable. Use `state`, PKCE and exact redirect URIs when using the authorization-code exchange. Use verified `sub` as identity, enforce email verification under the chosen enrollment policy, and require an authenticated, recently reverified local account plus fresh Google proof for linking. A matching email alone never links accounts. An email collision should direct users through an independently authenticated linking flow without disclosing account existence. Gmail delivery credentials are separate. [Google ID token verification](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token)

Future password reset requests return a generic response and use a separate `PASSWORD_RESET` challenge with a ten-minute expiry, shared abuse limits and verified mailbox delivery. Complete reset by consuming the proof and installing a new encoded password atomically. Revoke refresh families on reset and enforce revocation through the state check. Never authenticate as a side effect of recovery. Define a separate policy for Google-only users and administrators.

## Endpoint authorization

| Route | Access policy |
| --- | --- |
| `GET/HEAD /health` | Public in all profiles. |
| `POST /api/auth/register`, `/resend-otp`, `/verify-email` | Development only with registration enabled. Existing OTP and browser binding rules apply. |
| `GET /api/auth/csrf`, `POST /api/auth/login` | Development only with registration and JWT flags enabled. Login requires the CSRF exchange. |
| `POST /api/auth/refresh` and `/logout` | Same opt-in; CSRF required. Refresh requires live cookie. Logout revokes a recognized family and handles a missing cookie idempotently. |
| `GET /api/auth/me` | Same opt-in; valid bearer token and live account/session required. |
| `GET/HEAD /api/job-posts` and `/api/job-posts/{id}` | Anonymous public job view in development. |
| `POST /api/job-posts`, `GET/HEAD /api/admin/job-posts` and `/api/admin/job-posts/{id}` | Development with JWT and registration flags. Valid ADMIN bearer session required. |
| `POST /email/send` | Development with JWT and registration flags. Valid CANDIDATE bearer session required. |
| Unknown or other methods | Denied by default. |

The filters do not create servlet sessions or offer HTML or HTTP Basic login.
Production cannot enable development routes by setting the flags.
[Detailed authorization contract](authorization-architecture.md)

### Password recovery

Password-enabled accounts can recover from the same HTTPS browser in the
opt-in development JWT security chain. Recovery verifies a dedicated OTP,
issues a single-use authorization, changes the Argon2id password and
revokes all sessions. Production remains health-only, and administrator
recovery requires explicit development opt-in. See
[password recovery architecture](password-recovery-architecture.md).

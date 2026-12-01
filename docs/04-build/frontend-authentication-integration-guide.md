# Frontend authentication integration guide

Use React, TypeScript, Vite and a centralized HTTP client. Use relative URLs through same-origin HTTPS. For development, serve the frontend and API through the same trusted HTTPS origin, including when Vite proxies API requests. Preserve trusted scheme and host metadata at the proxy. Google POSTs explicitly require HTTPS and a same-origin Origin header. The server allows no cross-origin browser clients. Separate frontend and API origins require a separately reviewed CORS, cookie and CSRF design before deployment. Production currently exposes health only.

Keep access tokens, CSRF responses and account state in memory. Let the browser manage HttpOnly cookies with same-origin credentials (fetch credentials same-origin or equivalent). Do not use localStorage or sessionStorage for credentials. Centralize route guards, error handling and refresh. Role-aware navigation is UX. Server authorization remains authoritative.

## Endpoint inventory

Use JSON for request bodies shown below. All paths in this table are under /api/auth. Cookie-backed POSTs in the JWT chain need the CSRF cookie and X-CSRF-TOKEN. Registration has a separate same-origin JSON and Strict-cookie design without that header requirement.

| Method and path | Input and prerequisites | Result |
| --- | --- | --- |
| POST /register | fullName, email, password | 202 with message, sets registration cookie. |
| POST /resend-otp | email and registration cookie | Generic 202 with message. |
| POST /verify-email | email, otp as a six-digit string, registration cookie | 204, clears registration cookie. Invalid proof returns 400 invalid_verification. |
| GET /csrf | Browser cookie jar | 200 with headerName and token. |
| POST /login | email and password, CSRF header | 200 with accessToken, tokenType, expiresIn in seconds and user. Sets refresh cookie and clears CSRF cookie. |
| POST /refresh | Refresh cookie and CSRF header. Empty body. | Same grant as login, rotates refresh cookie. Invalid or reused token returns 401 and clears refresh cookie. |
| GET /me | Authorization: Bearer with access token | 200 with user. |
| POST /logout | CSRF header and refresh cookie when available. Empty body. | 204, clears refresh and CSRF cookies. |
| POST /google/attempt | CSRF header and same-origin HTTPS Origin. Empty body. | 200 with nonce and Google login-attempt cookie. |
| POST /google | credential containing the Google ID token, optional code, login-attempt cookie, CSRF header and same-origin HTTPS Origin | 200 grant, clears attempt and CSRF cookies. A 202 mailbox_verification_required response asks for mailbox OTP. |
| POST /google/link/attempt | Bearer, CSRF header and same-origin HTTPS Origin. Empty body. | 200 with nonce and Google link-attempt cookie. |
| POST /google/link | credential, current password, optional code, link-attempt cookie, Bearer, CSRF header and same-origin HTTPS Origin | 204, clears link cookie. A 202 mailbox_verification_required response asks for mailbox OTP. |
| POST /forgot-password | email and CSRF header | Generic 202 with message and browser binding cookie. |
| POST /resend-reset-otp | email, reset browser cookie and CSRF header | Generic 202 with message. Reuses browser binding. |
| POST /verify-reset-otp | email, otp as a six-digit string, reset browser cookie and CSRF header | 200 with message and reset-only authorization cookie. |
| POST /reset-password | newPassword, both reset cookies and CSRF header | 200 with message, clears both recovery cookies and revokes prior sessions. |

Passwords for registration and reset use the configured minimum (12 by default), up to 128 Unicode code points and 512 UTF-8 bytes, with no control characters. Preserve code leading zeros. Keep the registration, Google and recovery flow in the same browser. Account objects contain id, fullName, email, role and emailVerified. Valid roles are CANDIDATE and ADMIN.

## Browser flows

1. Register once and retain the registration cookie. Submit the latest OTP from that browser. The default registration code lasts five minutes. Resend after 60 seconds. The generic request response acknowledges processing. After 204, navigate to sign-in.
2. Fetch GET /api/auth/csrf before a protected POST and send the returned token using headerName. Fetch again after password or Google login and after logout before the next protected operation. Use the returned token, since the cookie itself is HttpOnly.
3. With Google Sign-In enabled, obtain a fresh server nonce and pass it to Google Identity Services. Submit its credential with the attempt cookie. For a mailbox 202, resubmit the same Google credential and add code within the proof window. Link an existing account by first signing in normally, then obtaining a link nonce and proving the current password. Email equality alone cannot link. Restart the attempt after stale or consumed proof.
4. For recovery, request once and wait for the response before submitting anything else. The reset OTP defaults to ten minutes. Resend after the cooldown while the unverified attempt is active. A verified OTP gives a five-minute reset authorization. Submit a new password with both cookies. Clear local access and account state and direct the user to sign in. Neither proof stage creates a login grant.
5. Use the current user from /me or a successful token grant. Public development reads use GET /api/job-posts and GET /api/job-posts/{id}. A candidate with a bearer may POST /email/send with one application JSON part and one resume PDF part. Populate candidate identity from the signed-in account. Admin-only routes are POST /api/job-posts and GET /api/admin/job-posts and /api/admin/job-posts/{id}. Bearer-only protected job and application routes are exempt from the CSRF token check.

## Session coordination and errors

On reload, fetch the CSRF token, then attempt one refresh with the cookie. Use /me to validate state when needed. If refresh is denied, clear in-memory authentication and show sign-in. An access JWT lasts 15 minutes by default. The refresh session has a seven-day absolute cap and a 24-hour inactivity window. Logout clears local credentials and revokes the server session when the cookie is recognized. Report a failed logout request accurately because local state alone cannot revoke a server session.

Use one shared refresh promise per tab. Queue concurrent protected requests behind it. Across tabs, serialize refresh and logout with a same-origin Web Lock or another demonstrably exclusive browser coordinator. After taking the lock, send the request with the latest browser-managed cookie and CSRF token. Broadcast session invalidation or state changes using BroadcastChannel without sending credentials. Each tab can obtain its own in-memory access token through a serialized refresh. Where coordination is unavailable, use a single refresh-owning tab or require reauthentication. Concurrent use of one refresh token triggers family revocation. A lost refresh response can leave an ambiguous rotation outcome, so avoid automatically retrying that POST.

- 401 on a protected resource can trigger one coordinated refresh. Never loop on login, Google proof, reset proof or refresh 401. Retry safe requests once after a grant. For a mutation, verify whether it was sent or completed before repeating it.
- 403 forbidden indicates a permission or origin failure. For csrf_invalid, rebootstrap CSRF and retry at most once where replay is safe. A proxy-level CORS rejection can have a different body.
- 429 rate_limited uses Retry-After where supplied. Respect the delay. Certain email limits deliberately return a generic 202, 400 or 401, so use a visible local resend cooldown and avoid polling.
- Read application/problem+json status and code, with title, detail and supported validation errors where present. Display a safe fallback for non-JSON responses. Keep credentials out of diagnostics.
- Do not retry application submission or Google linking automatically after an ambiguous network error.

## Cookie inventory

All listed cookies are host-only, Secure, HttpOnly and SameSite=Strict. No JavaScript read or write is required.

| Cookie | Path and default lifetime | Lifecycle |
| --- | --- | --- |
| __Host-gjn-registration | /, 30 minutes | Set by registration. Resend and verification use it. Successful verification clears it. |
| __Host-gjn-csrf | /, browser session | Created by CSRF bootstrap. Login and logout clear it, including successful Google login. |
| __Host-gjn-refresh | /, remaining idle/absolute session window | Set by password or Google login, rotated by refresh, cleared by logout or invalid refresh. |
| __Host-gjn-google-login | /, 5 minutes | Created for login attempt, reissued for mailbox proof, cleared on successful login. |
| __Host-gjn-google-link | /, 5 minutes | Created for current user, reissued for mailbox proof, cleared on successful link. |
| __Host-gjn-reset-browser | /, 1 hour | Created by forgot-password when absent, renewed with valid browser input, cleared after reset. Server-side challenge validity is shorter. |
| __Secure-gjn-reset-authorization | /api/auth/reset-password, 5 minutes | Created after successful OTP verification. Requires matching browser cookie. Cleared on reset and single-use server-side. |

[API fixtures](../../api-tests/README.md) | [Authentication architecture](../03-design/authentication-architecture.md) | [Recovery architecture](../03-design/password-recovery-architecture.md)

# Google Sign-In setup

Existing administrators can use an already linked identity or link Google
after authenticating and confirming their current password. New accounts
created through Google are candidates. [Owner provisioning guide](admin-provisioning-guide.md)

Google Identity Services (GIS) returns an ID credential to a JavaScript popup callback. Serve browser authentication through the frontend's own trusted HTTPS origin. Development can opt in. Production candidate Google Sign-In requires a coordinated database, Render and Vercel activation.

## Google Cloud Console

1. For this release, reuse the existing Gmail sender web client ID for candidate authentication. Keep the existing Gmail sender credentials as configured. The Google authentication verifier uses public signing keys and the client ID. Candidates use the GIS button for identity only.
2. In **Google Auth Platform**, complete **Branding** with the app name, support email and developer contact. Add the homepage, privacy policy and required authorized domains for public use. Follow the console's domain ownership and brand verification prompts when applicable.
3. Under **Audience**, choose **External** for public candidates or **Internal** for users in one Workspace organization. For an External project in Testing, add the acceptance accounts under **Test users** where applicable. Google makes exceptions to some Testing restrictions for basic identity scopes.
4. Under **Clients**, open the existing web application client. Add the exact browser origin under **Authorized JavaScript origins**, including the port for local testing (for example, `https://localhost:8443`). Use origins without paths. Preserve existing Gmail redirect URIs. The GIS JavaScript popup callback needs no additional redirect URI.
5. Copy the web client ID to `GOOGLE_SIGN_IN_CLIENT_ID` and use the same value in the frontend. Enable registration, JWT authentication and `GOOGLE_SIGN_IN_ENABLED=true` on the development instance. Use the existing trusted HTTPS setup and verify the origin in the browser. Configure the existing OTP mail sender and enable OTP delivery for third-party email acceptance.
6. Add `https://get-job-now-frontend.vercel.app` as the production JavaScript origin and complete applicable branding and publishing steps.

[Google GIS setup](https://developers.google.com/identity/gsi/web/guides/get-google-api-clientid) · [Google OAuth production policy](https://developers.google.com/identity/verification/authentication-policy-compliance)

For local TLS termination, follow the loopback-only proxy setup. Enable
forwarded header handling only when the application is reachable through the
trusted proxy. The application must see the original HTTPS scheme and port so
the browser origin check succeeds. [Existing local TLS procedure](../testing/authentication-integration-test-plan.md#windows-and-vs-code-https)

## Browser contract

1. Fetch `GET /api/auth/csrf` and keep the returned masked `token` in memory. The response includes `headerName` and sets `__Host-gjn-csrf`. Send the token in `X-CSRF-TOKEN` on POSTs and use same-origin requests with browser cookies.
2. POST `/api/auth/google/attempt` for sign-in or `/api/auth/google/link/attempt` for linking with an empty body. The latter requires the current Get Job Now bearer JWT. The API returns `200 {"nonce":"…"}` and sets `__Host-gjn-google-login` or `__Host-gjn-google-link` for five minutes. Starting another attempt for the same purpose replaces the browser cookie.
3. Load Google's hosted GIS script. Initialize with the web client ID, the returned `nonce`, popup mode and a credential callback, then render the Google button. Initialize for the current attempt before rendering. Follow Google's CSP and popup guidance for the app shell.
4. POST `{"credential":"<callback credential>"}` to `/api/auth/google`. For linking, POST `{"credential":"<callback credential>","password":"<current password>"}` to `/api/auth/google/link` with `Authorization: Bearer <access token>`. Send `Content-Type: application/json` on both requests. The browser supplies the same-origin `Origin` header. Keep the credential and password out of logs and persistent frontend storage.
5. After `202 mailbox_verification_required`, add the six-digit `code` to the original JSON and submit again before either the attempt or the credential expires. The API re-verifies the credential and proof. Discard sensitive values when the flow completes or is abandoned.

Sign-in returns `200` with `accessToken`, `tokenType` set to `Bearer`, `expiresIn` in seconds and `user` with `id`, `fullName`, `email`, `role` and `emailVerified`. The browser stores `__Host-gjn-refresh`. All four cookies are host-only, Secure, HttpOnly, SameSite=Strict and use `Path=/`. Fetch fresh CSRF proof before refresh or logout. Linking returns `204` and the current session continues. Failed credentials or proof return a generic `401`. Invalid CSRF, proxy or origin returns `403`. The IP quota returns `429` with `Retry-After`. A database failure returns `503`. Use the existing password sign-in and linking entry point for eligible existing accounts.

The Vercel handler must forward the original browser Origin, relevant cookies, CSRF header, request content type and bearer token for link routes. It must relay each upstream `Set-Cookie` independently and preserve no-store responses. It must add `X-GJN-Beta-Proxy` using its server-side secret after building the outbound header allowlist. Keep the secret server-side. Pin the Render destination and keep the route and method allowlist narrow.

Use GIS authentication for basic identity data. Gmail authorization and Google refresh tokens stay in the mail sender integration. [GIS JavaScript API](https://developers.google.com/identity/gsi/web/reference/js-reference) · [Google token verification](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token)

## C4-B production activation

1. Keep Render `GOOGLE_SIGN_IN_ENABLED=false` until database and proxy readiness are verified. Compare the Render `GOOGLE_SIGN_IN_CLIENT_ID`, Vercel `VITE_GOOGLE_SIGN_IN_CLIENT_ID` and Google Cloud web client ID. Confirm the authorized JavaScript origin and GIS browser behavior under the site's CSP and popup settings.
2. Validate the Google grant and rollback scripts on the pinned isolated Neon target. With owner approval, review the production runtime catalog against the candidate baseline, apply the additive grants as the schema owner and confirm the post-grant inventory. The [readiness query](../../tools/auth-integration/production-google-readiness.sql) reads catalog metadata only. [Grant](../../tools/auth-integration/production-google-permissions.sql) · [Rollback](../../tools/auth-integration/production-google-permissions-rollback.sql)
3. Gate the Google UI and the two Vercel sign-in routes separately from password auth. The current UI shows Google when auth and the client ID are configured on HTTPS, while the Vercel handler denies Google requests. Vercel must construct the upstream proxy header itself and discard any browser-supplied value. Verify that the deployed proxy rejects unapproved routes and cross-origin requests and that direct requests to Render are denied. For linking, add the two nested proxy routes, allowlist the link cookie, forward the bearer token and add the frontend UI.
4. Coordinate owner-approved backend and frontend enablement. Validate Google sign-in for a new candidate and a returning candidate, and repeat password and OTP regression checks with explicitly approved live fixtures. If linking ships in C4-B, include an active password account, a rejected automatic email collision and successful linking with the current password. For third-party mailboxes, include the OTP continuation and rejection of reused proof.
5. To roll back, disable the Google UI, proxy routes and Render flag, then drain Google requests before revoking the additive grants. The grant rollback retains candidate accounts, identities and existing sessions for subsequent review.

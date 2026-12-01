# Google Sign-In setup

Existing administrators can use an already linked identity or link Google
after authenticating and confirming their current password. New accounts
created through Google are candidates. [Owner provisioning guide](admin-provisioning-guide.md)

Google Identity Services (GIS) returns an ID credential to a JavaScript popup callback. Serve the frontend and API from the same trusted HTTPS origin. Google Sign-In is available in opt-in development only.

## Google Cloud Console

1. Select or create a Cloud project for candidate authentication. Keep the Gmail sender OAuth client, client secret, refresh token and permissions separate. Use separate web clients for development and future production.
2. In **Google Auth Platform**, complete **Branding** with the app name, support email and developer contact. Add the homepage, privacy policy and required authorized domains for public use. Follow the console's domain ownership and brand verification prompts when applicable.
3. Under **Audience**, choose **External** for public candidates or **Internal** for users in one Workspace organization. For an External project in Testing, add the acceptance accounts under **Test users** where applicable. Google makes exceptions to some Testing restrictions for basic identity scopes.
4. Under **Clients**, select **Create client**, then **Web application**. Add the exact browser origin under **Authorized JavaScript origins**, including the port for local testing (for example, `https://localhost:8443`). Use origins without paths. Leave **Authorized redirect URIs** empty for the popup callback.
5. Copy the web client ID to `GOOGLE_SIGN_IN_CLIENT_ID` and use the same value in the frontend. Enable registration, JWT authentication and `GOOGLE_SIGN_IN_ENABLED=true` on the development instance. Use the existing trusted HTTPS setup and verify the origin in the browser. Configure the existing OTP mail sender and enable OTP delivery for third-party email acceptance.
6. For future production, add the exact public HTTPS origin to the production client and complete Google's applicable branding and publishing steps. Production API authentication remains closed under the existing profile gate.

[Google GIS setup](https://developers.google.com/identity/gsi/web/guides/get-google-api-clientid) · [Google OAuth production policy](https://developers.google.com/identity/verification/authentication-policy-compliance)

For local TLS termination, follow the loopback-only proxy setup. Enable
forwarded header handling only when the application is reachable through the
trusted proxy. The application must see the original HTTPS scheme and port so
the browser origin check succeeds. [Existing local TLS procedure](../testing/authentication-integration-test-plan.md#windows-and-vs-code-https)

## Browser contract for the future React client

1. Fetch `GET /api/auth/csrf` and keep the returned masked token in memory. Send the token in `X-CSRF-TOKEN` on POSTs and use same-origin requests with browser cookies.
2. POST `/api/auth/google/attempt` for sign-in or `/api/auth/google/link/attempt` for linking. The latter requires the current Get Job Now bearer JWT. The API returns a five-minute `nonce` and sets a Secure, HttpOnly, SameSite=Strict cookie for that purpose. Starting another attempt for the same purpose replaces the browser cookie.
3. Load Google's hosted GIS script. Initialize with the web client ID, the returned `nonce`, popup mode and a credential callback, then render the Google button. Initialize for the current attempt before rendering. Follow Google's CSP and popup guidance for the app shell.
4. POST `{"credential":"<callback credential>"}` to `/api/auth/google`. For linking, POST `{"credential":"<callback credential>","password":"<current password>"}` to `/api/auth/google/link` with the bearer JWT. The browser supplies the same-origin `Origin` header. Keep the credential and password out of logs and persistent frontend storage.
5. After `202 mailbox_verification_required`, add the six-digit `code` to the original JSON and submit again before either the attempt or the credential expires. The API re-verifies the credential and proof. Discard sensitive values when the flow completes or is abandoned.

Sign-in returns `200` with `accessToken`, `tokenType` set to `Bearer`, `expiresIn` and the safe user DTO. The browser stores the usual HttpOnly refresh cookie. Fetch fresh CSRF proof before refresh or logout. Linking returns `204` and the current session continues. Failed credentials or proof return a generic `401`. Invalid CSRF or origin returns `403`, and the IP quota returns `429`. Offer the existing password sign-in and linking entry point without inferring account existence from a sign-in error.

Use GIS authentication for basic identity data. Gmail authorization and Google refresh tokens stay in the mail sender integration. [GIS JavaScript API](https://developers.google.com/identity/gsi/web/reference/js-reference) · [Google token verification](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token)

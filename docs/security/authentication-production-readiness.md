# Authentication production readiness

AUTH-009 introduces a disabled-by-default candidate gate for `production`. With the flag off, the backend serves only GET and HEAD `/health`. With valid configuration and deliberate activation, it can serve candidate registration, email verification, password login, refresh and logout, account identity, and candidate password recovery. Google Sign-In and linking also require their own enabled flag and OAuth client ID. Administrator login and recovery, public discovery, job management, and application email remain closed in production. See [AUTH-009 evidence and activation checklist](../codex-evidence/GJN-AUTH-009.md).

The direct Render health endpoint and sampled read-route denials were verified during the [health-only smoke review](../codex-evidence/GJN-DEPLOY-BE-002-C.md). The effective deployment profile and build identity remain unconfirmed. The fixed health response checks reachability, and feature activation still requires the production gates below.

The authentication foundation can support local GJN-JOB-001 development under the owner approval for continued local product development. Production authentication activation remains blocked. The production profile currently serves GET and HEAD /health and denies authentication, application and job routes.

| Capability | Implemented | Offline verified | PostgreSQL verified | Live acceptance pending | Production blocker | Deferred improvement |
| --- | --- | --- | --- | --- | --- | --- |
| Registration, OTP, password login | Yes | Yes | Registration and OTP races, persistence and rollback | HTTPS browser and real registration OTP | Sender credentials, HTTPS, abuse controls | Load sizing and timing measurement |
| Access JWT, refresh, logout | Yes | Yes | Rotation, replay, logout and expiry | Cookie lifecycle and multiple tabs | Keys, reliable browser coordination and telemetry | Rotation drill and operational dashboards |
| Google Sign-In and linking | Yes | Yes with mocked provider | Creation, linking, mailbox and ownership races | Dedicated client, consent and browser flows | Authorized origin and approved provider configuration | Account-management UX |
| Administrator authorization and CLI | Yes | Yes | Synthetic promotion, revocation and rollback | Owner-controlled provisioning and admin login | MFA, recovery policy, trust and least-privilege tooling | Phishing-resistant enrollment and recovery operations |
| Password recovery | Yes | Yes | Single-use reset, eligibility, audit and concurrent revocation | Browser and real reset email | Recovery key, sender approval, timing assessment | Reviewed retention and alerts |
| Job privacy and candidate application | Yes | Yes | Public projection and stored-data protection | Role and identity checks through browser | Sender policy and authenticated application abuse controls | Broader job data in GJN-JOB-001 |
| Production hosting | Health-only profile | Fail-closed tests | Disposable branch only | Deployment readiness | Owner release approval and the gates below | Additional deployment environments |

## Production gates

- Protect the production Neon branch and retain distinct migration and least-privilege runtime roles. V1–V10 and verified JDBC TLS were checked during the owner-approved production database preparation. Confirm the hosted service uses that target, rehearse restoration before activation, and require separate owner approval for future migration or production database checks. [Production database preparation](../codex-evidence/GJN-DEPLOY-BE-002-A.md)
- Use separate managed JWT and OTP/recovery signing material. Define key custody, rotation, emergency revocation and reuse prevention. Record revocation of the previously exposed Gmail refresh token and rotation of the corresponding OAuth secret before further live Gmail use or production activation. Verify OAuth consent requirements, sender scopes and authorized Google Sign-In client origin for the intended audience.
- Approve the production HTTPS domain, trusted ingress configuration and same-origin UI/API routing. Validate trusted proxy configuration, forwarded client identity, shared-IP behavior, request quotas, account and IP policies, request size and hashing concurrency. Set alert thresholds for refresh replay, recovery abuse, admin transitions, repeated mail failures and rate saturation. Log metadata without secrets or application payloads.
- Publish owner-approved privacy policy and terms. Approve record retention, backups, restoration tests, and any privacy deletion process for challenges, sessions, identities and audit records.
- Complete the controlled browser and Gmail acceptance plan. Provision an owner-approved administrator via the dedicated CLI only after the target and role are independently confirmed.
- Prefer phishing-resistant WebAuthn/passkeys or hardware security keys for administrator MFA, with at least two enrolled authenticators and step-up for sensitive actions. A managed identity provider with enforced phishing-resistant MFA is another option after trust and claims policy review. TOTP can serve as a transitional fallback with explicit approval. Define audited support recovery with offline recovery material and separate owner authorization. Keep email-only administrator password recovery disabled in production.

Require route-specific quotas and replay protection under GJN-APP-003 before public application email activation. These activation gates do not prevent local job feature development against synthetic development data. Readiness for implementation, live acceptance and production activation are separate owner decisions.

## Configuration inventory

Only variable names and documented defaults are listed. Keep actual secrets in the relevant local or hosted secret store.

| Variable names | Purpose and environment | Classification |
| --- | --- | --- |
| SPRING_PROFILES_ACTIVE, PORT | Explicit production profile and runtime listener. Development is the application default. | Deployment configuration |
| DB_URL, DB_USERNAME, DB_PASSWORD | PostgreSQL datasource. Production requires values from the deployment environment and verified TLS. Development can use private local .env. | Sensitive endpoint and role metadata. Password secret. |
| GJN_AUTH_REGISTRATION_ENABLED, GJN_AUTH_JWT_ENABLED, GOOGLE_SIGN_IN_ENABLED, GJN_AUTH_ADMIN_PASSWORD_RECOVERY_ENABLED, GJN_AUTH_OTP_DELIVERY_ENABLED | Default-off development features. JWT requires registration, Google requires JWT, and administrator recovery requires explicit opt-in. | Feature policy |
| GJN_AUTH_JWT_SIGNING_KEY, GJN_AUTH_OTP_HMAC_KEY | Independently generated Base64 keys of at least 32 decoded bytes for access JWT and OTP/browser/recovery digest material. Required when the relevant development features are enabled. | Secret |
| GJN_AUTH_JWT_ISSUER, GJN_AUTH_JWT_AUDIENCE | Token namespace and intended audience. Use distinct environment identifiers. | Public security metadata |
| GJN_AUTH_ACCESS_TOKEN_TTL, GJN_AUTH_REFRESH_ABSOLUTE_TTL, GJN_AUTH_REFRESH_IDLE_TTL | Default 15 minutes, 7 days and 24 hours. | Session policy |
| GJN_AUTH_VERIFICATION_OTP_TTL, GJN_AUTH_RESET_OTP_TTL, GJN_AUTH_RESET_AUTHORIZATION_TTL, GJN_AUTH_OTP_MAX_ATTEMPTS, GJN_AUTH_MIN_PASSWORD_LENGTH | Registration/recovery policy. Defaults 5 minutes, 10 minutes, 5 minutes, 5 attempts and minimum 12 characters. | Authentication policy |
| GJN_AUTH_OTP_RESEND_COOLDOWN, GJN_AUTH_OTP_DELIVERIES_PER_HOUR, GJN_AUTH_REQUESTS_PER_IP_HOUR, GJN_AUTH_REQUESTS_PER_EMAIL_ACTION_HOUR | Delivery defaults 60 seconds and five per rolling hour. Request limits default 60 per IP and 20 per address/action per anchored hour, with a stricter Google mailbox limit. | Abuse policy |
| GOOGLE_SIGN_IN_CLIENT_ID | Dedicated Google web client, allowed origin and verified audience. | Public client identifier |
| GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET, GOOGLE_REFRESH_TOKEN | Separate authorized Gmail sender. The client secret and provider refresh token require secret custody. | Client identifier and secrets |
| GJN_ADMIN_PROVISIONING_ENABLED, GJN_ADMIN_DB_HOST, GJN_ADMIN_DB_NAME, GJN_ADMIN_DB_ROLE, GJN_ADMIN_DB_PASSWORD | Process-local owner CLI activation and verified target. Clear after the approved command. | Control and sensitive metadata. Password secret. |
| MIGRATION_EXPECTED_DB_ROLE, FLYWAY_URL, FLYWAY_USER, FLYWAY_PASSWORD | Importer and migration tooling role checks. External Flyway uses independently approved scoped credentials. | Sensitive metadata and password secret |

Development imports optional .env as properties and enables Flyway. Production rejects mixed profiles, requires deployment-supplied datasource values and disables startup Flyway. The Docker build copies pom.xml and src. Git, Docker and Maven exclude common private paths. The local integration marker is managed outside the repository. No private environment file was inspected.

[Security findings](authentication-security-review.md) | [Live acceptance](../testing/authentication-live-acceptance-plan.md) | [AUTH-007 verification](../codex-evidence/GJN-AUTH-007.md)

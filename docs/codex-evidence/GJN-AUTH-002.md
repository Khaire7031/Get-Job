# GJN-AUTH-002 — User persistence and candidate registration

Implemented on the GJN-AUTH-001 repository baseline at `b409e3f`. The owner approved JWT, email/password and future Google Sign-In, six-digit email OTP, owner-controlled admin provisioning, a seven-day refresh session with inactivity expiry, and password recovery. The original GJN-AUTH-001 decision favored browser sessions for simpler revocation. JWT is the owner-approved direction, and the updated design specifies short-lived access credentials, hashed and rotated opaque refresh credentials, and a live account/session check wherever immediate revocation is required. [Architecture](../03-design/authentication-architecture.md) · [Original assessment](GJN-AUTH-001.md)

## Repository and implementation

- The cached Spring Boot 4.2.0 BOM manages Spring Security 7.2.0. The existing build targets Java 17. The repository uses MVC, Bean Validation, JPA, Flyway, PostgreSQL, centralized `ApiExceptionHandler` and JUnit/Mockito with JaCoCo. V1 was the only checked-in migration. No applicable `AGENTS.md` was found. The three untracked design files from AUTH-001 were retained and reconciled.
- `POST /api/auth/register` is opt-in under development only and unavailable in production, including mixed-profile configurations. The strict JSON contract returns a generic `202` for new and repeat submissions. It creates a pending candidate and an initial challenge in one transaction. Named-constraint conflict handling leaves existing accounts, passwords and challenges untouched. The response states that email verification is unavailable in this build and includes no identity, secret, cookie or token.
- Spring Security Crypto and Bouncy Castle provide Argon2id with a versioned encoder ID. No web security starter or default-generated login is introduced. Password validation covers Unicode and long passphrases without trimming or truncating. OTP generation uses `SecureRandom`, preserves leading zeros, and stores only an account-, purpose- and challenge-bound HMAC-SHA-256 digest. The challenge service serializes issuance and consumption on the user row, limits attempts and enforces expiry. A configured secret of at least 32 Base64-encoded random bytes is required when registration is enabled.
- Additive V2 creates `users`, `user_identities` and `verification_challenges`. It retains job posts and adds no seed users or admin accounts. Google identity rows are keyed by provider and verified subject in preparation for separately approved linking. Production Flyway startup remains disabled. [Schema and planned V3](../03-design/authentication-database-design.md)

## Changed files

| Area | Files |
| --- | --- |
| Application | `src/main/java/com/pdk/job/auth/` includes `RegistrationEnabled`, `RegistrationConfig`, `AuthController`, `RegistrationRequest`, `User`, `UserRepository`, `RegistrationService` and `VerificationChallengeService`. |
| Database and configuration | `V2__create_users_and_registration_challenges.sql`, `pom.xml`, `application-development.properties` and `.env.example`. |
| Tests and fixtures | `AuthControllerTest`, `RegistrationGateTest`, `RegistrationServiceTest`, `PasswordValidationTest`, `VerificationChallengeServiceTest`, `api-tests/auth/register.http` and `api-tests/auth/negative-tests.http`. |
| Documentation | Root and REST Client READMEs, the two auth design documents, superseding note in AUTH-001 evidence, and this record. |

## Verification

| Check | Result |
| --- | --- |
| Offline Maven clean verify | Passed. 156 tests, 0 failures, 0 errors, 0 skips. 22 auth tests. |
| Importer regression | Passed 20 checks (6 transaction/lock, 7 snapshot, 7 destination). |
| Overall JaCoCo | 95.41% line (645/676), 91.96% branch (366/398). |
| Auth JaCoCo | 95.35% line (123/129), 97.67% branch (84/86). |
| Java | Temurin 25.0.4.1 runtime. Main and test compilation used release 17. Packaged controller class major version 61. No Java 17 runtime run. |
| Packaged Spring Boot JAR | Verified both migration files, registration controller, challenge service, Spring Security Crypto 7.2.0 and Bouncy Castle 1.83. No Spring Security Web or Config JAR. The packaged application was not started. |
| Whitespace | Git diff check and explicit whitespace scan of new files passed. |

## Pending integration and owner approval

A disposable PostgreSQL run remains necessary to verify V2 against an empty and populated V1 database, Hibernate validation, concurrent normalized-email inserts, transaction rollback during challenge issuance, and serialized OTP attempt and consumption behavior. No local PostgreSQL or container executable was available. The tests exercise the Java/MVC paths with mocks. The SQLite importer regression is independent of auth and does not verify PostgreSQL compatibility.

Keep this build and the auth fixtures in controlled development. No real service calls, production/Neon migration, live email, Google authentication, JWT or refresh implementation, password reset endpoint, account provisioning, deployment or Git staging/commit/push was performed.

Recommend GJN-AUTH-003 for OTP delivery, resend, verification and abuse controls after owner approval. Use a separate approved transport, enforce cooldown and shared quotas, and require a fresh password from the mailbox holder at verification to prevent pre-registration takeover. Plan GJN-AUTH-004 for JWT/session lifecycle and its additive refresh schema. Schedule Google linking, recovery, admin provisioning and existing route protection under separately approved work.

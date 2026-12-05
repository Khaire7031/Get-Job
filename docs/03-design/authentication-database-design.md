# Get Job Now authentication database design

V1 creates `job_posts` with UUID primary key and unique nullable `post_url`. GJN-AUTH-002 adds `V2__create_users_and_registration_challenges.sql`. V2 leaves V1 and existing job records intact. Production Flyway startup remains disabled and Hibernate continues schema validation. V2 must be applied separately with approval before starting the updated app on a V1-only production schema. Hibernate discovers the User entity even when the registration route is disabled.

## V2 schema

| Table | Columns and integrity |
| --- | --- |
| `users` | `id uuid` PK, `full_name varchar(480)`, `email varchar(254)`, `normalized_email varchar(254) COLLATE "C"` with named UNIQUE constraint, nullable `password_hash text` for future Google-only accounts, `role text` constrained to `CANDIDATE/ADMIN`, `status text` constrained to `PENDING_VERIFICATION/ACTIVE/DISABLED`, nullable `email_verified_at timestamptz`, and `created_at/updated_at timestamptz` defaulting to current timestamp. Other fields are required. Active requires proof time, and pending disallows it. Future mutations must maintain `updated_at`. |
| `user_identities` | `id uuid` PK, `user_id uuid` FK with delete cascade, `provider text` constrained to `GOOGLE`, `provider_subject varchar(255)`, and `created_at/updated_at timestamptz` with current timestamp defaults. All required. Unique provider/subject binds a verified Google identity and unique user/provider supports at most one identity per provider per user. Provider email is unnecessary for identity lookup. |
| `verification_challenges` | `id uuid` PK, `user_id uuid` FK with delete cascade, `purpose text` constrained to `EMAIL_VERIFICATION/PASSWORD_RESET`, `challenge_digest bytea` constrained to 32 bytes, `expires_at timestamptz`, `attempt_count integer` default zero, `max_attempts integer` positive, nullable `consumed_at/invalidated_at timestamptz`, and `created_at timestamptz` with current timestamp default. Other fields are required. Attempts are bounded by the record's limit and expiry must follow creation. |

Indexes cover canonical account lookup, provider subject lookup, user/FK queries and challenge expiry. A partial unique index allows one unconsumed and noninvalidated challenge per account and purpose. An expired or exhausted challenge is invalidated by its replacement. Native `INSERT ... ON CONFLICT ON CONSTRAINT uq_users_normalized_email DO NOTHING` assigns role and status server-side and lets the database arbitrate concurrent duplicate requests without poisoning the transaction. The challenge is created only for the request that inserts the user.

Challenge issuance and consumption lock the user row in the same transaction. Issuance invalidates the previous open challenge. Verification compares a fixed-size HMAC in constant time, increments attempts on well-formed mismatches, and marks successful proof consumed. The keyed digest binds challenge UUID, user UUID, purpose and six decimal digits. Use a standard Base64-encoded random secret of at least 32 bytes from deployment configuration. Rotating this key invalidates outstanding codes, so coordinate planned reissuance. Database rows contain no OTP plaintext. GJN-AUTH-003 uses this issuance history for its resend and cooldown policy.

## V3 abuse protection

V3 creates an expiry-indexed auth_abuse_counters table with a 32-byte keyed
bucket identifier, expiry and request count. Atomic upserts serialize
admission for a given IP or address/action bucket. V3 also adds a
user/purpose/creation-time index for the rolling delivery limit and cooldown.
Issuance UUIDs already provide attempt binding in V2. V2 is unchanged.

Keep challenge history for at least the larger of one hour and the configured
cooldown. For controlled operation, prune expired challenge and counter rows
in bounded maintenance batches after their retention windows. Cleanup of
challenge rows must coordinate with the user-row lock to avoid racing with
consumption or replacement. Automatic cleanup is deferred before wider release.

## V4 registration browser binding

V4 adds nullable registration_digest, registration_expires_at and
registration_challenge_id columns to users. The CHECK requires all three for
a bound pending candidate, including a 32-byte keyed digest. Activation
clears all three while retaining the original Argon2id hash. The challenge UUID
references the current challenge logically. The locked service verifies the
user, purpose and challenge together. This avoids coupling challenge
retention to a user foreign key. Pre-V4 pending registrations lacked browser
proof and must be replaced through controlled re-registration. V1–V3
checksums are preserved.

## V5 refresh sessions and tokens

V5 adds refresh_sessions with UUID PK, user FK, UTC creation, last successful
activity and absolute deadline timestamps, and nullable revocation time and
reason. Index the owner and absolute expiry. refresh_tokens holds a UUID PK,
family FK, unique 32-byte SHA-256 digest, issuance and expiry times, plus
nullable consumption, revocation and replacement UUID. A composite self-FK
keeps replacement within the same family. A partial unique index permits
only one current token. The previous migration files are preserved.

Under READ COMMITTED, the service finds and locks the family by token digest,
then re-reads the token while holding that lock. It marks the old token spent,
inserts the new digest, links the replacement and advances activity atomically.
An observed replay revokes the family and its tokens in the same transaction.
Keep consumed digests until the family reaches absolute expiry so old tokens
remain recognizable. For cleanup, delete expired session rows in bounded
batches selected by the expiry index. Foreign keys cascade to tokens. Preserve
any separately approved audit records. The cleanup scheduler is future work.

Future profile, resume and application records can reference the user UUID.
Application history may reference job_posts after retention and deletion
policies are defined.

## V6 Google Sign-In attempts

V6 adds `google_auth_attempts` with a keyed proof digest, indexed expiration,
an optional keyed mailbox-code digest and a failed attempt count. Proof digests
bind the nonce, the browser secret and either sign-in or the linking user UUID.
Expired entries are removed when new attempts start. An atomic delete spends a
nonce. A mailbox continuation is bound to the same proof plus the verified
subject and email. Row locking serializes failed guesses and successful code
consumption. Raw nonces, cookie secrets, ID tokens and OTPs are absent from the
table.

The V2 `user_identities` table retains its foreign key and unique indexes on
provider/subject and user/provider. Account creation, identity insertion and
session issuance share one transaction. A competing identity insertion rolls
back an uncommitted candidate or pending-account conversion. Linking locks and
validates the active candidate row before inserting the identity and preserves
the existing UUID, role and password.

## V7 administrator provisioning audit

`admin_provisioning_audit` records an event UUID, target user UUID with a
foreign key, the fixed promotion event and owner CLI source, prior and new
roles, and timestamp. The target and timestamp index supports account
history lookup. Promotion locks the account, updates its role, revokes
prior sessions and tokens, and inserts one audit event in the same
transaction. Credentials and email addresses are absent from the audit.

### V8 password recovery

The password_reset_attempts table has one row per user. A unique challenge
reference ties the browser digest to a PASSWORD_RESET verification
challenge. The nullable unique authorization digest and state-dependent
expiry support OTP verification followed by single-use password reset.
The account lock protects state transitions. A successful reset deletes
this row and revokes refresh sessions and tokens in the same transaction.

The password_reset_audit table stores the event UUID, administrator UUID
and event timestamp. It stores no credentials. The expiry index supports
attempt cleanup. Preserve historical challenges for at least the rolling
delivery window and configured cooldown. See the
[recovery retention details](password-recovery-architecture.md).

## V13 account role constraint

V13 replaces the `users_role_check` constraint to admit `CANDIDATE`, `HR`
and `ADMIN`. The same non-null text column still holds one role per account.
The migration performs no data updates and adds no tables, columns or indexes.
PostgreSQL takes an exclusive table lock and validates the replacement check.
Run it in an approved migration window. The application still reads and
writes the existing columns and authenticates only enabled roles, so V13
is unnecessary for candidate authentication on a V12 production database.

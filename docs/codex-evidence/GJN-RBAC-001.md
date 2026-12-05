# GJN-RBAC-001 — Three-role backend foundation

## Scope and decisions

The owner approved one role per account, candidate-only public signup, future invitation-only recruiting and separate trusted Admin provisioning. The owner reported prior candidate password, OTP and Google acceptance and a public Vercel frontend. Repository source and prior evidence corroborate the candidate-only proxy gate and restricted Google grants. Hosted acceptance and current hosting settings were outside this run. Automatic deployment remains On Commit by owner decision.

Codex traced signup, Google identity collisions, recovery, session rotation, profile ownership, Admin job authorization, trusted provisioning, and the production proxy gate. The existing JWT has a user ID and session ID. Permissions come from the current account and session in PostgreSQL. Candidate registration and new Google accounts already receive a server-assigned role. Existing Admin promotion already uses an account lock, revokes sessions and tokens, and audits the change transactionally.

## Implementation

- Added HR to the Java role model and introduced V13. It replaces the check on the existing non-null `users.role` column without updating records or adding tables or indexes. PostgreSQL must lock the table and validate the replacement constraint.
- Allowlisted eligible password login, session issuance, refresh and current-user roles. HR and unsupported roles cannot authenticate. Existing linked Google sign-in shares the session issuance gate. The provisioning CLI explicitly rejects HR and other ineligible roles.
- Kept the existing owner-scoped candidate profile, Admin job routes and production candidate-only proxy controls. No HR endpoint or role update API was introduced.
- Updated the authorization and database design and frontend contract. The design records future invitation, company association, recruiter approval, resource scoping, suspension, and GJN-ADMIN-002 gates.

## Verification on 5 December 2026

| Story | Criteria | Evidence |
| --- | --- | --- |
| Account owner holds one role and retains their existing data | AC-01–03, AC-12 | Isolated fresh migration and upgrades from populated V1 and V12 passed. V13 retained both account IDs, roles and password hashes, allowed HR, and rejected unknown and null roles. |
| Public candidate can sign up without choosing privileges | AC-04–05 | Password and Google controller tests exercised injected roles and nested registration input. Candidate-only writes and Google collision checks were reviewed. |
| Candidate and recruiter cannot cross private route boundaries | AC-06–08 | Offline role and disabled-route tests passed. The PostgreSQL fixture rejected HR password, linked and unlinked Google, existing bearer and refresh sessions, and owner CLI promotion. |
| Administrator retains authorized job management | AC-09 | Development Admin job and publication regression tests passed offline. |
| Sessions use current account state and established authentication behavior | AC-10–11, AC-13 | Offline security regressions passed. Isolated Google ownership, concurrent promotion with revocation and one audit row, and restricted candidate runtime grants passed. |
| Frontend consumer can route by role while existing grants keep their shape | AC-14 | Contract reviewed against current controller responses and route gates. |
| Release owner retains control of production | AC-15 | Only the isolated fixture and approved development schema were written. Production database, activation flags and privileged accounts were outside scope. |

The managed development Java listener on loopback port 3000 was stopped before editing V13. Process metadata inspection and the first stop were denied in the sandbox. A process-path and listener check preceded the approved stop.

The wrapper failed with a Windows launcher null-array error. The cached Maven distribution initially could not resolve the cached Boot parent under restricted file access. Running the cached distribution with the existing workspace cache and approved normal Windows file access resolved it. The focused command `mvn.cmd -o -Dtest=AuthControllerTest,GoogleSecurityTest,TokenSecurityTest,ProductionCandidateSecurityTest,ProductionGoogleSecurityTest test` ran 53 tests with one failure. The new route test prepended a second bearer prefix. Reusing the fixture's complete header fixed the request.

Java 17 `mvn.cmd -o clean verify` with the same cache passed 365 tests with zero failures, errors or skips in the offline suite. Maven produced the executable JAR and JaCoCo report. The PostgreSQL integration profile was outside that invocation. No performance measurement was made.

## Isolated and development acceptance

The owner approved guarded PostgreSQL acceptance, development V13 and restart, and publication conditional on those checks. The Neon launcher verified the authenticated `auth-integration-test` branch, exclusions for production and development, its direct endpoint, `gjn_auth_integration` database and `gjn_auth_it` role. JDBC `verify-full` passed certificate and hostname checks, and current and session roles matched. The ACL and independent marker checks passed. The backend TLS diagnostic was false, as covered by the documented exception for this verified client connection.

`Invoke-NeonAuthIntegration.ps1 -Mode Test -TestMethods <seven scenarios>` ran the Java 17 Maven PostgreSQL profile offline. All seven passed with zero failures, errors or skips. Production-profile startup on V12 passed Hibernate validation with Flyway disabled, returned health 200, and denied sampled business routes. A separate V12 fixture passed the restricted candidate and Google permissions, write and escalation denials, and grant rollback. The generated runtime login was removed and the post-run schema inventory was zero. The earlier 365-test offline suite was reused.

The development launcher matched the independently approved development endpoint, database and role through branch metadata, then verified client TLS and V1–V12 checksums in a read-only transaction. The verified Java 17 JAR applied V13 with the Flyway target pinned to `public`. A second read-only check validated all 13 checksums and the replacement role constraint. The development account count stayed at zero. The packaged JAR remained on loopback port 3000 with DevTools restart, Google and live OTP delivery disabled. GET and HEAD health returned 200. Anonymous current-user, profile, Admin and HR requests returned 401, login without CSRF returned 403, and invalid registration and OTP inputs returned 400.

## Publication and remaining limits

Changes cover `User`, `RefreshSessions`, `ApiSecurityConfig`, `AdminProvisioning`, V13, four auth test files, three design and contract documents, this record and the master index. The original prompt and verification summary are preserved privately. Local baseline was `1f667d1` on `main`. Existing C4-C edits are outside the milestone. Hosted CI and the exact Render deployment are verified after publication and recorded separately to avoid embedding a commit's own SHA.

The first partial-staging check rejected the Windows-generated index patch before staging any files. The retry writes the Git patch with LF line endings so only the RBAC row enters the commit.

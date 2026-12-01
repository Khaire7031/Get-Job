# GJN-JOB-001 | Implementation and offline evidence

Implemented on main at 51a39f65fff61e413d248bd0980bf0d8828bfb5c on 1 December 2026. The index and worktree were clean on entry. No applicable AGENTS.md was found in the workspace or checked parent. The V1 schema and 39-field contract were inspected in source. A read-only aggregate of the local SQLite job table found 39 columns and one ACTIVE row. No PostgreSQL data or credentials were accessed.

## Delivered

- Added administrator replacement, status updates and soft archival using the established bearer-session chain. Existing administrative JSON remains compatible, and record-level responses include an ETag.
- Added bounded write validation, duplicate URL conflict handling on create and replacement, and V9 optimistic locking.
- Added explicit draft creation while keeping the existing omitted-status behavior. Archived jobs remain available to administrators and hidden from public reads and new applications.
- Added shared public projection for short filtered labels, safe LinkedIn locations, ISO dates and skills arrays. Contact records and unstructured original descriptions and instructions remain available to authorized administrators.
- Reused the existing application eligibility predicate, verified candidate identity, stored recruiter recipient, consent and PDF validation. Email tests used mocked Gmail.

## Offline verification

| Check | Result |
| --- | --- |
| Maven wrapper clean verify -o | 303 passed, including 126 authentication tests. Zero failures, errors and skips. |
| SQLite importer regression | 20 passed, including six transaction/lock, seven snapshot and seven destination checks. |
| JaCoCo overall | 96.29% line (1819/1889), 89.71% branch (924/1030). |
| JaCoCo authentication | 96.67% line (1075/1112), 92.23% branch (522/566). |
| JaCoCo job controller | 100% line (31/31), 100% branch (8/8). |
| JaCoCo job service | 97.62% line (123/126), 81.82% branch (54/66). |
| JaCoCo public projection | 100% line (76/76), 77.94% branch (53/68). |
| JaCoCo shared job request | 100% line (22/22), 90% branch (27/30). |
| PostgreSQL integration | 28 scenarios compiled offline. Four new scenarios plus updates to the existing fresh migration and projection checks. |
| Java and artifact | Maven compiled with release 17 on the installed Temurin 25.0.4.1 JDK. Sampled application and job classes in the JAR reported classfile major 61. All nine migration entries match source. The archive check found no credential or marker filenames and only placeholder values for configured secrets. |
| Migration and Git integrity | All eight published migrations match HEAD. Git diff whitespace checks and checks of new files passed. |

The sandboxed wrapper failed to launch. The final wrapper build ran with approved access to the installed JDK and cache. Windows PowerShell required a process-level execution policy override and an explicit EnvFile argument for the importer. Regression mode exits before reading the EnvFile. One earlier Maven run caught a text encoding change in the existing MIME test fixture during editing. The original fixture spelling was restored and a clean run passed. Java 17 runtime execution was outside this verification.

## Changed files

| Area | Files |
| --- | --- |
| Security | ApiSecurityConfig.java, TokenSecurityTest.java |
| Job API and mapping | JobPostController.java, JobPostRequestDTO.java, CreateJobRequest.java, JobStatusRequest.java, AdminJob.java, PublicJob.java |
| Service and persistence | JobPostService.java, JobPost.java, V9__add_job_post_version.sql |
| Tests | JobPostControllerTest.java, JobLifecycleTest.java, EmailServiceTest.java, AuthPostgresIT.java |
| Fixtures | admin-retrieval.http, admin-update.http, admin-status.http, admin-archive.http, admin-authorization.http, create-job.http, get-all-jobs.http, get-job-by-id.http, negative-tests.http, api-tests/README.md |
| Documentation | README.md, authorization-architecture.md, job-management-architecture.md, job-database-design.md, job-management-api-guide.md, job-management-integration-test-plan.md, GJN-JOB-001.md |

## Initial offline handoff

At the initial offline handoff, execution of the prepared PostgreSQL suite was pending. The original 24 scenarios had passed across the separate AUTH-007 runs. The initial phase performed no PostgreSQL migration, live email, Google OAuth request or deployment. Production stays health-only. Application email activation remains gated by GJN-APP-003 quotas and replay protection and the existing readiness requirements.

[Architecture and privacy policy](../03-design/job-management-architecture.md) · [Database design](../03-design/job-database-design.md) · [Job API guide and public response](../04-build/job-management-api-guide.md) · [PostgreSQL integration plan](../testing/job-management-integration-test-plan.md) · [Fixtures](../../api-tests/README.md)


## Owner review and acceptance

The owner approved the existing 39-field administrative contract, UUIDs, explicit drafts with the retained ACTIVE default, full replacement semantics, quoted versions, 412 stale conflicts, 409 duplicate conflicts, dedicated status changes, terminal archival, explicit archival of legacy states, additive V9, conservative public projection, verified candidate identity and the health-only production gate. Future administrator UI should explicitly create drafts. Publication is pending owner review.

| Story | Acceptance criteria | Evidence and scope |
| --- | --- | --- |
| Administrator manages a listing | Create a draft, publish, replace, close and archive. A hidden job returns the same public 404 as a missing job. | Lifecycle and MVC tests. Full UI acceptance remains future work. |
| Candidate evaluates a job anonymously | Public list and detail expose active public jobs with consistent structured information. | MVC projection and authorization cases. Partially satisfied for discovery detail. Reviewed public descriptions and application instructions remain pending. |
| Recruiter receives legitimate applications privately | Public responses omit contact fields. The existing authenticated application workflow uses verified candidate identity and a stored recruiter recipient. | Projection, authorization and mocked mail tests. Live delivery and abuse controls remain pending. |
| Owner preserves data and reduces manual handling | Job identity and history survive edits and archives, duplicate URLs fail and historical records survive V9. | Service and PostgreSQL migration, uniqueness and rollback assertions. Productivity impact is expected and unmeasured. |
| Concurrent administrator avoids overwriting changes | Missing and unsupported preconditions fail. Stale writes receive 412. Concurrent edits, status changes and archive races have one winning write. | MVC precondition checks and PostgreSQL race assertions. |

### Technical and privacy review

- Conditional mutation requires one strong numeric ETag. Missing, malformed, weak, wildcard, multiple and stale conditions fail. Matching no-op transitions preserve the version and timestamp.
- A full replacement checks the resulting state whenever an ACTIVE job is public. A private ACTIVE row may be hidden or edited privately. Changing it to PUBLIC, ANYONE or the legacy unspecified visibility rechecks the deadline and labels. Existing ACTIVE rows are not automatically expired.
- Role checks use the current account and session. Revoked sessions and disabled accounts cannot resolve current authorization. Tests exercise anonymous and candidate failures, revoked credentials, unsupported methods and the production gate.
- Public list and detail use the same projector. Email and phone punctuation or digits are excluded from labels alongside recognized contact words and recorded names. Obfuscated information phrased as ordinary text can evade automated screening. Arbitrary prose stays private. Link checks require the exact approved hostname, HTTP(S), no credentials, custom port, query or fragment, and narrowly defined raw paths. Encoded paths and misleading hostnames are rejected. A third-party page can redirect or change after publication. No live URL checks were performed.
- Uncovered defensive branches include unusual legacy JSON shapes, some combinations of nullable fields and nonstandard provider failures. Targeted tests prioritize exposure, publication eligibility and loss of edits without changing coverage exclusions.
- Alternatives considered during implementation included changing the default to draft, publishing raw descriptions with automated redaction, and physical deletion. The selected contract preserves existing defaults, omits unreviewed prose and retains archived records.

### Follow-up requirement

Track administrator-reviewed public descriptions, public-safe application instructions, verified company career and application links, and a human publication review as a follow-up to JOB-002 or a later ingestion or job-management milestone. Keep the approved public fields separate from private source and recruiter data. GJN-APP-003 quotas and replay protection remain required for application email activation.

The remaining job roadmap includes bulk ingestion, stronger candidate discovery through search, filtering and pagination, and automatic job expiration. These remain follow-up requirements. The synthetic demo and repository publication leave the live authentication, Gmail, administrator provisioning, production database and HTTPS acceptance gates open. [Production readiness](../security/authentication-production-readiness.md)

### SDLC evidence

| Stage | Actual evidence |
| --- | --- |
| Understand | Owner requirements and user stories above |
| Plan | Scope decisions and the job integration test plan |
| Design | Job architecture, database design, lifecycle and API contracts |
| Build | Job endpoints, DTOs, validation and V9 |
| Test | Maven, SQLite, PostgreSQL and artifact verification |
| Deploy | Pending. Production remains health-only |
| Operate | Pending. No live operation or impact measurements in this milestone |
| Automate | Regression tests and pinned PostgreSQL launcher with read-only inventory |

The stage structure is provisional. The original implementation and owner-review prompts were preserved from their attachments. The current runtime session reference is held locally when available. No original implementation session identifier was inferred.

[Competition case study and demo](job-001-case-study.md) · [Master evidence index](master-evidence-index.md)

### Review changes and commands

The review added targeted tests for public eligibility after replacement, null legacy status, unsafe and unclassified source links, contact-like skills and unsupported administrator methods. PostgreSQL assertions cover the version column catalog definition, the existing URL uniqueness constraint, and a race between replacement and archival. The historical upgrade test pins the V8 target explicitly. The V8-to-V9 test also checks existing candidate and Google identity rows. These changes affect tests and the integration launcher only. Application code and migrations are unchanged from the offline handoff.

The approved command was `Invoke-NeonAuthIntegration.ps1 -Mode Test -NeonCli <installed CLI> -PostgresDriver <cached driver>`. The launcher performs control-plane verification followed by an independent read-only JDBC proof, then runs `.\mvnw.cmd -o -Pauth-postgres-integration "-Dtest=AuthPostgresIT" test`. The launcher reruns the read-only proof to inventory generated schemas and clears its process-local credentials. No marker rotation or branch changes were performed.

### PostgreSQL run history

Authenticated control-plane metadata matched the approved project, disposable branch ID, pinned direct endpoint, database and dedicated role. The development and production branch IDs were excluded. Read-only JDBC confirmed certificate and hostname verification under `sslmode=verify-full`, both database roles, the database name and the independent private marker. The backend reported `ssl=false`, recorded as diagnostic under the existing Neon policy. The starting generated-schema inventory was zero.

| Run | Executed | Passed | Assertion failures | Execution errors | Skips | Surefire suite time |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Full suite | 28 | 27 | 1 | 0 | 0 | 680.76 s |
| Focused upgrade rerun | 2 | 2 | 0 | 0 | 0 | 271.025 s |

The first run verified fresh V1–V9, the populated V8 upgrade, duplicate URL races, stale replacement and status races, edit-versus-archive, public/admin data separation and rollback. The V5 upgrade scenario's final historical step expected exactly one V8 migration but selected the latest target, so Flyway applied both V8 and V9. The assertion reported one expected and two actual after 107.475 seconds. The correction pins V8 explicitly and preserves all assertions. No scenario deadline was changed.

Windows PowerShell surfaced redirected Maven stderr as a terminating error after Surefire wrote the full report, before the launcher reached its original postflight. The launcher now runs the final read-only verification from `finally` and preserves the Maven status. The focused command uses the same launcher and a validated `-TestMethods` selection for the historical test and the augmented V8 upgrade test.

The focused run passed `upgradeFromV5PreservesExistingUsersJobsAndIdentities` in 115.576 seconds and `populatedV8UpgradeAddsZeroVersionAndPreservesUnknownStatusAndPrivateData` in 76.352 seconds. Across the two runs, 28 distinct scenarios passed out of 30 executions, including 29 passing executions and the one original assertion failure. The focused preflight inventory found zero generated schemas, confirming cleanup from the full run. The final read-only inventory also found zero. The launcher cleared its temporary credentials and preserved the disposable branch, the independent marker and the existing environment file. Sanitized per-scenario summaries are held locally.

### Owner-review file inventory

| Area | Files changed during owner review |
| --- | --- |
| Verification | AuthPostgresIT.java, NeonAuthIsolation.java, Invoke-NeonAuthIntegration.ps1, JobLifecycleTest.java, JobPostControllerTest.java, TokenSecurityTest.java |
| Tracked evidence and instructions | AGENTS.md, docs/codex-evidence/README.md, master-evidence-index.md, job-001-case-study.md, GJN-JOB-001.md, job-management-integration-test-plan.md |
| Private evidence exclusions | .gitignore and .dockerignore |

The private directory holds the original prompts, current runtime session reference and sanitized test summaries. Git confirmed the directory is ignored and contains no tracked files. Docker exclusion was verified from the root ignore rule and the Dockerfile's explicit copy paths. A Docker build was outside this milestone.


### Final offline regression and publication check

| Check | Owner-review result |
| --- | --- |
| Maven wrapper clean verify -o | 314 passed, including 126 authentication tests. Zero failures, errors or skips. Maven time 1 minute 12 seconds. |
| SQLite importer RegressionTest | 20 passed. Windows PowerShell used Process Bypass and explicit EnvFile, which regression mode never reads. |
| Overall JaCoCo | 96.29% line, 90.58% branch |
| Authentication JaCoCo | 96.67% line, 92.23% branch |
| Job controller JaCoCo | 100% line, 100% branch |
| Job service JaCoCo | 97.62% line, 86.36% branch |
| Public projection JaCoCo | 100% line, 86.76% branch |
| Job request validation JaCoCo | 100% line, 90.00% branch |
| Artifact | Java release 17 compilation and sampled classfile major 61. Packaged V1–V9 match source. No private evidence, marker or credential files found. Secret properties use placeholders. |
| Git | V1–V8 match HEAD. Whitespace and ignore checks passed. main at 51a39f6 with 21 modified, 19 new and zero staged files. |

The final offline build compiled the 28 integration scenarios without running them again. The owner approved publication of the verified implementation and sanitized evidence. Production remains health-only and live email readiness is a separate decision.

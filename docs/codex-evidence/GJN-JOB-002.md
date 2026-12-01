# GJN-JOB-002 | Offline implementation and verification

Get Job Now now accepts batches of structured jobs, provides advisory validation and creates eligible records as private drafts. Administrators approve a separate public description, application instructions and links before using the existing publication operation. The implementation is provider-independent and can accept structured rows from a future extraction workflow.

Baseline for this work was local main at 6e6f89f, the JOB-001 owner-approved checkpoint. The implementation keeps the existing job lifecycle, exact URL uniqueness and bearer authorization. The owner specified the scope, synthetic data, offline verification and separate approval gates for PostgreSQL and publication. Codex inspected the existing components, selected the design, wrote the implementation, tests and documentation, and ran the offline checks. The prior auth and lifecycle features, migrations through V9, PostgreSQL isolation machinery and SQLite importer were already present.

## Stories and acceptance

| Role and story | Acceptance |
| --- | --- |
| Administrator can enter jobs in bulk | AC-01, AC-05, AC-06, AC-10 |
| Administrator can preview defects and correct individual rows | AC-01 to AC-04, AC-09 |
| Administrator can retry safely and preserve existing records | AC-03, AC-04, AC-07, AC-08, AC-19 |
| Administrator can prepare and explicitly publish reviewed jobs | AC-11, AC-12, AC-15, AC-16 |
| Candidate can read reviewed descriptions, instructions and links | AC-12 to AC-14, AC-16 |
| Recruiter can keep private source and contact data private | AC-11, AC-13, AC-14 |
| Product owner can reuse intake for future extraction | AC-02, AC-05, AC-17, AC-18, AC-20 |

The table distinguishes behaviors verified offline from database-backed assertions awaiting owner approval.

| ID | Result and evidence |
| --- | --- |
| AC-01 Preview without writes | Offline pass. JobIngestionServiceTest verifies zero create and transaction calls. Isolated database assertion prepared. |
| AC-02 Actionable row errors | Offline pass. Ingestion tests exercise required fields, formats, bounds, status and protected fields. |
| AC-03 Detect stored duplicates | Offline pass with mocked lookup. Partial import PostgreSQL scenario covers the real lookup on retry. |
| AC-04 Detect batch duplicates | Offline pass. First valid occurrence wins, including after an invalid occurrence. |
| AC-05 Persist accepted drafts | Offline pass for server-controlled DRAFT and commit reporting. PostgreSQL version, timestamp and persistence checks prepared. |
| AC-06 Accept independent valid rows | Offline pass for independent transaction commit and rollback calls. SQL constraint isolation prepared. |
| AC-07 Preserve existing records | Offline pass for skipped duplicate and insert-only path. PostgreSQL unique-row and retry checks prepared. |
| AC-08 Enforce URL uniqueness under concurrency | Pending isolated PostgreSQL. Existing unique constraint preserved. Mixed single-create and bulk races compile. |
| AC-09 Revalidate preview | Offline pass. A source URL observed between preview and execution is rejected. |
| AC-10 Reconcile row outcomes and summary | Offline pass. Ingestion and MVC tests cover ordering, outcome names and summary counts. |
| AC-11 Require current administrator | Offline pass. TokenSecurityTest verifies candidate, anonymous and inactive-session denial on all new routes. Shared credential tests cover current roles, claim tampering and account/session checks. |
| AC-12 Store approved descriptions | Offline pass at service and MVC boundaries. Actual PostgreSQL persistence prepared. |
| AC-13 Exclude raw source | Offline pass. Public detail returns reviewed text and excludes the raw field. Existing public projection regression passes. Populated upgrade check prepared. |
| AC-14 Screen instructions and links | Offline pass. Review tests exercise private text, markup, unsafe schemes, user-info, LinkedIn lookalikes and profile paths. |
| AC-15 Reject stale review | Offline pass for stale and missing preconditions. Concurrent review on PostgreSQL prepared. |
| AC-16 Require explicit publication | Offline pass. Review preserves DRAFT and public draft is 404. Existing status operation controls publication. |
| AC-17 Preserve authentication and jobs | Offline pass. All 340 tests passed, including all 129 authentication tests. |
| AC-18 Keep production health-only | Offline pass. Production endpoint and database configuration tests pass. |
| AC-19 Verify and document retry limits | Offline pass for exact URL recheck and repeated null-URL creation semantics. Database retry assertion prepared. |
| AC-20 Preserve authentic evidence | Original prompt, local run records, offline report summaries and JaCoCo XML preserved in the ignored evidence directory. A separate session identifier was unavailable. |

## Verification and corrections

| Check | Observed result |
| --- | --- |
| .\mvnw.cmd clean verify -o | 340 tests, zero failures, errors and skips. Maven reported 59.365 seconds for the final build. |
| Authentication subset | 129 tests, zero failures, errors and skips. |
| SQLite Import-JobPosts.ps1 -Mode RegressionTest | 20 passed. Six transaction and lock, seven snapshot, seven destination checks. |
| PostgreSQL IT compilation | 32 scenarios. The 28 existing scenarios were retained and four added. Execution awaits owner approval. |
| Synthetic fixtures | Generated 1, 10, 50, 100 and 101 rows and a 2,097,239-byte oversized body. Parsed outputs matched expected counts. |
| Archive | All 97 application class files report major 61. V1 through V10 packaged bytes match source SHA-256 digests. Packaged secret properties use placeholders. Credential, private marker, evidence and environment file names were absent in the archive check. |
| Workspace | Git whitespace checks passed. V1 through V9 match the checkpoint. Private evidence is ignored by Git and excluded by the existing Docker rule. |

| JaCoCo scope | Line | Branch |
| --- | --- | --- |
| Overall | 96.33% | 89.00% |
| Authentication | 96.68% | 92.23% |
| JobImportController | 90.91% | 91.67% |
| JobIngestionService | 96.10% | 78.46% |
| Shared request validation DTO | 95.65% | 90.00% |
| JobPostController | 100.00% | 100.00% |
| JobPostService | 98.58% | 87.14% |
| Public review methods | 98.11% | 79.41% |
| PublicJob projection and privacy | 99.19% | 80.41% |

The initial wrapper could not locate its distribution in default sandbox execution and java was unavailable on PATH. An approved local read located the bundled Temurin JDK. The Maven wrapper then ran offline with that JDK and the local cache. Windows PowerShell initially blocked the SQLite script and could not resolve java. The successful regression used a process-scoped execution policy, explicit unused EnvFile and the local JDK.

The first Maven suite found that null reviewed fields altered the exact unreviewed admin response shape. Codex omitted those fields until populated. The next attempt found an ambiguous Mockito and Hamcrest method in the added tests, which was corrected to use the unambiguous matcher. The next suite identified the global JDBC redaction property as incompatible with the production driver-property gate. Codex scoped it to the development profile. The fixture generator initially evaluated its default directory too early on Windows PowerShell. It now resolves the path after parameter binding. The first coverage extraction targeted CSV, and the corrected extraction read the generated XML. No verification counts were carried forward from failing attempts.

## Design and deliverable inventory

| Area | Files and decisions |
| --- | --- |
| HTTP and security | ApiSecurityConfig, JobImportController, JobPostController, JobImport and PublicJobContent. Reuse bearer authorization and ETags. Cap JSON bytes, count and response errors. |
| Service and projection | JobIngestionService, JobPostService, AdminJob, PublicJob, JobPost and JobPostRepository. Use independent per-row transactions, exact URL matching and separate reviewed detail. Ordinary replacement clears review. |
| Persistence and diagnostics | V10__add_reviewed_job_content.sql, application.properties and application-development.properties. Add four nullable fields, avoid raw payload storage, disable JDBC bind logging and redact development PostgreSQL error details. |
| Tests | JobIngestionServiceTest, JobLifecycleTest, TokenSecurityTest, ProductionEndpointGateTest and AuthPostgresIT. |
| Manual fixtures | Five job import and review HTTP files, New-SyntheticBulkFixtures.ps1 and the API tests README. |
| Documentation | Job ingestion architecture and API guide, job database and management design updates, job management API guide update, integration and demonstration plan, this record, case study and master evidence index. |

The source URL uniqueness constraint is the durable concurrency control. Atomic whole-batch writes and savepoints were evaluated. Independent row commits meet the partial success requirement with more database round trips. Request-level idempotency is a focused follow-up that would require durable row receipts and crash recovery. Exact non-null URLs are retry protected. Null URLs, tracking variants and other source aliases can still duplicate records. An interrupted request can have committed earlier rows. Editorial review and syntax checks cannot independently verify a destination or detect all sensitive content.

## SDLC evidence and owner handoff

| Stage | Supporting contribution |
| --- | --- |
| Understand | User stories, legacy contract review and recruiter privacy requirements |
| Plan | Acceptance mapping, scope decisions and owner approval boundaries |
| Design | Ingestion architecture, review invalidation rules and migrations |
| Build | API, DTOs, services, projection and additive V10 |
| Test | Offline tests, packaged artifact inspection and compiled isolated integration scenarios |
| Automate | Maven regression and reproducible synthetic fixture generation |
| Deploy and Operate | Pending outside this implementation phase |

Raw timings from the Maven suite are test execution observations. Database ingestion and administrator productivity remain unmeasured. The expected benefit is less repetitive entry and clearer correction before publication. Use the isolated performance plan and equivalent individual versus bulk workflows to measure the difference.

Owner review should check the API and privacy decisions, then separately approve the isolated PostgreSQL run. Git publication is a separate approval after review and verification. Work stayed in the main working tree at the published checkpoint. No changes were staged, committed or pushed. Production remained health-only throughout offline verification.

The original prompt and actual test results are under .codex-evidence-local/prompts and .codex-evidence-local/test-reports. Shared docs contain sanitized summaries only. [Ingestion architecture](../03-design/job-ingestion-architecture.md) [API contract](../04-build/job-ingestion-api-guide.md) [Integration, measurements and demonstration](../testing/job-ingestion-integration-test-plan.md) [Competition case study](job-002-case-study.md)

## Owner review and approved verification

The owner accepted draft-first structured ingestion, a 100-row ceiling, independent commits, versioned public review, conservative invalidation on every ordinary replacement and the exact-URL retry model. The owner authorized isolated PostgreSQL integration and bounded measurement, and retained separate Git publication approval. The original prompts are preserved locally. No separate session identifier was available.

The review traced request parsing, byte and row caps, shared validation, duplicate ordering, transaction completion, authorization and public projection. Existing row outcomes distinguish recognized persistence constraints from request-level resource and transaction failures. New tests cover oversized streams without a declared length, scalar coercion and protected fields, and a failed transaction commit that stops later rows without reporting success. The public screen now rejects common written-out mailbox patterns and phone numbers separated by slashes. Editorial review remains necessary because the screening cannot recognize every private instruction, obfuscated detail or untrusted destination.

The PostgreSQL verification adds assertions for populated V9 candidate, administrator and linked identity preservation, V10 nullable text definitions, invalid and duplicate rows next to independent commits, and review races with replacement, publication and archive. The review race case checks that a database-rejected review and duplicate-URL replacement both preserve the prior review and version. The tagged performance case is opt-in and runs through the same existing isolation launcher. A missing or ambiguous import response still requires checking drafts before retrying. Future UI guidance is in the API guide. Neither a new response field nor an idempotency store was added.

The initial preflight verified the authenticated project to exact branch mapping, excluded branches, direct endpoint, database, current and session roles, verifier-enforced certificate and hostname, independent marker and private file ACL. The preflight inventory was zero. The provider backend TLS flag was false and diagnostic under the existing exact-target policy. The integration fixture uses synthetic data and drops only guarded generated schemas. The launcher now suppresses connection-string lines in its forwarded Maven output and the fixture redacts PostgreSQL error details. The initial launcher logs included a credential-free JDBC diagnostic before filtering was added. Shared evidence and preserved summaries omit those diagnostics.

The full 32-scenario run completed in 787.089 seconds with 31 passes and a Hikari pool initialization error during V9 upgrade. There were zero assertion failures and skips. The launcher completed read-only postflight and found zero owned fixture schemas. It did not retry the entire suite. The focused selection completed in 288.537 seconds. The expanded V9 preservation and review-race cases passed in 86.325 and 12.003 seconds respectively. The expanded partial-import case reported a JDBC I/O error caused by a connection reset. Final inventory again found zero generated schemas. The launcher retained the established integration deadlines. A single-scenario retry was launched for the expanded partial-import assertions.

The single expanded partial-import retry passed in 6.265 seconds. Across the initial and focused runs, 33 distinct integration scenarios passed in 36 executions. There were 34 passing executions, two infrastructure errors, zero assertion failures and zero skips. The expanded V9 test verified candidate, administrator and linked identity preservation along with the original job UUID, version, private fields and the four nullable V10 columns. The expanded import case verified no preview writes, invalid and duplicate row outcomes, independent version-zero drafts and failed-row rollback. Existing URL uniqueness and mixed creation races passed in the full run. The new review race passed with a single winner, stale-version rejection, rollback and status visibility checks.

AC-01, AC-03, AC-05 through AC-08, AC-12, AC-13, AC-15 and AC-19 now also have PostgreSQL-backed evidence for the applicable persistence or concurrency behavior. The role, projection, malformed-body, explicit publication and production-gate assertions use the offline tests. The original privacy and business-impact limitations still apply.

The interrupted connection failures left no fixture schemas. The launcher checked ownership and zero generated schemas before and after each run. Temporary integration environment variables were cleared by the launcher. The disposable branch and private marker were retained.

The dedicated benchmark passed one opt-in case with two trials each at 1, 10, 50 and 100 rows. The 100-row trials previewed in 274 to 295 ms and imported in 56.659 to 56.976 seconds, with 70 committed drafts, 10 invalid rows and 20 duplicates each. Hibernate prepared one statement for preview and 141 for import. Postflight found zero generated fixture schemas. These isolated service measurements exclude HTTP and editorial work. The complete results and manual worksheet are in the integration plan. Human productivity remains unmeasured.

### Final owner-review verification and publication recommendation

| Check | Final owner-review result |
| --- | --- |
| .\mvnw.cmd clean verify -o | 347 passed in 55.157 seconds, including 130 authentication tests. No failures, errors or skips. |
| SQLite importer | 20 checks passed in regression mode. |
| Coverage | Overall 96.38% line and 89.34% branch. Authentication 96.68% and 92.23%. Import controller 95.45% and 100%. Import service 96.10% and 80.00%. Shared request validation 95.65% and 90.00%. Public review methods 98.11% and 82.35%. Public projection 99.19% and 81.76%. |
| Packaged artifact | All 97 application class files use major version 61. V1-V10 are packaged with matching hashes. Published V1-V9 are unchanged. Credential and private evidence path and placeholder checks passed. |
| Privacy and cleanup | Git and Docker exclusions checked. Final isolated schema inventory was zero. No deployment artifact was published. |
| Working tree | main remains at 6e6f89f with 20 modified tracked paths and 17 new paths. The index is empty. |

The overall branch result improved from the implementation handoff's 89.00% and remains below the JOB-001 baseline of 90.58%. Remaining branches include invalid runtime limit values, alternate Bean Validation annotation paths and passthrough of non-duplicate application failures in intake. The review and projection still have defensive branches for legacy contact data and URL or name variants. Offline tests, real PostgreSQL concurrency and constraint rollback, and malformed and obfuscated input tests cover the central safety paths. Exclusions were unchanged.

This phase changed PublicJob and the targeted lifecycle, token security and ingestion tests. It extended AuthPostgresIT, added JDBC diagnostic redaction to DisposablePostgres and added opt-in benchmark mode to Invoke-NeonAuthIntegration.ps1. It updated the ingestion API guide, integration and demonstration plan, milestone record, case study and master index. Locally preserved summaries include the original full failure, focused failure, single retry, benchmark and final offline checks. Performance is measured at the service boundary only. Keep administrator productivity, durable request replay, future extraction and production rollout as separate follow-ups.

Recommend owner approval review for Git publication of the verified milestone. Keep private evidence excluded and production health-only. Application email activation remains subject to its existing separate readiness gates. No repository publication, integration to a protected branch or deployment was performed.

### Final owner approval

The owner approved Git publication of the verified JOB-002 implementation and accepted the documented null-source-URL retry limitation. The publication review compared the unchanged application and test sources to the completed offline handoff and reconciled the sanitized PostgreSQL and benchmark reports. It reused those results. Git publication is separate from deployment and production activation.

| 100-row trial | Preview | Import | Committed drafts | Invalid | Duplicate | Prepared statements, preview / import |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | 295 ms | 56.659 s | 70 | 10 | 20 | 1 / 141 |
| 2 | 274 ms | 56.976 s | 70 | 10 | 20 | 1 / 141 |

Derived means are 284.5 ms for preview and 56.8175 seconds for import. Dividing 140 committed drafts by 113.635 seconds of combined measured import time yields approximately 1.23 drafts per second. Prepared statement counts measure Hibernate statement preparation. The benchmark did not measure network round trips or administrator time.

Before production activation, confirm revocation and rotation of previously exposed Gmail OAuth credentials, live registration OTP and password recovery, live Google Sign-In and browser authentication acceptance, administrator provisioning and MFA and recovery policy, OTP timing, trusted proxy and shared-IP rate limiting, authentication retention and cleanup, application quotas and replay protection, production database protections and migrations, hosting and HTTPS, and bulk import timeouts. Production remains health-only.

The next planned workflow milestone is GJN-CODEX-001, Reusable Agent Skills and Development Workflow Automation. Its scope covers requirements analysis, implementation, QA, security review, PostgreSQL integration, competition evidence and Git publication. The owner approved this as future work following publication.

# GJN-INT-002-A — Backend API integration readiness

**Local handoff complete. Milestone partially complete.** The owner approved the backend contract for publication. Live browser proxy acceptance belongs to the frontend integration milestone. Production is scoped to health only.

## Scope and decisions

| Role | User story | Acceptance evidence |
| --- | --- | --- |
| Owner | I can prepare frontend integration without activating production features or deploying unexpectedly. | Production gate tests and approval boundary, AC-09, AC-15, AC-18 |
| Frontend developer | I can implement against exact routes, typed shapes and predictable problem handling. | [Frontend handoff](../04-build/frontend-backend-integration-contract.md), AC-01–05, AC-07–08, AC-11–13, AC-17 |
| Candidate | I can restore a session safely and avoid duplicating applications or account actions during transport failure. | Handoff session and retry rules, AC-07–08, AC-12 |
| Administrator | I can detect stale writes and reconcile partial import success. | ETag and import contract, AC-02, AC-11, AC-14 |
| Security engineer and competition reviewer | I can trace source, measurements and approvals while keeping private material separate. | Route comparison, regression, exclusion checks and limits, AC-06, AC-10, AC-14–16 |

The owner specified local-only preparation and separate production and publication gates. Codex manually applied requirements analysis, implementation planning, QA verification, security review, competition evidence and Git publication readiness. Native invocation is not claimed. Codex traced controllers, DTOs, security and error handling, compared the route matrix to source, reviewed the proxy trust boundary, ran offline regression and packaging, and prepared the handoff. Existing Java code supports the documented development contract. Source review identified the need to verify forwarded request metadata and origin handling at the deployment boundary. Enabling arbitrary forwarded headers or permissive CORS would weaken that boundary. An approved future change, if needed, should be scoped to verified ingress plus explicit browser acceptance. No application source or dependency changes were made.

GJN-DEPLOY-BE-002-C remains partial. Its five documentation changes still exist and were preserved. No new owner evidence confirmed the deployed SHA, active profile, production database wiring or actual Render deployment behavior. The frontend sibling at `868d12c7a5785b7d5fd39d79f5454a5d872ee703` already contained modified and untracked work, including health proxy artifacts, at initial frontend inspection. Codex inspected configuration and Git status read-only and did not modify that repository.

## Verification

| Check | Actual result |
| --- | --- |
| PowerShell regex inventory of class and method mappings, compared with the handoff matrix | 29 direct Java mappings matched. The matrix has 30 rows including implicit HEAD health, and groups implicit HEAD with four GET job routes. Zero mapping differences. |
| Offline wrapper `mvnw.cmd -o -B -ntp -Dmaven.repo.local=<existing-cache> verify` | Failed during wrapper bootstrap with a null-array error. No tests started. |
| Direct invocation of cached Maven 3.10.1 using existing Java 25 in the restricted shell | Failed before tests with an error loading the Java security configuration. No trust settings were changed. |
| Cached Maven `mvn.cmd -o -B -ntp -Dmaven.repo.local=<existing-cache> verify` with approved tool escalation | Build succeeded in 1 min 34 s on 2026-12-03 IST. 350 tests passed, zero failures, errors or skips. Existing compiled inputs were up to date. No PostgreSQL integration profile ran. |
| Coverage report | JaCoCo reported 96.39% lines (2,005/2,080), 89.39% branches (1,070/1,197) and 96.92% instructions (11,540/11,907). The normal incremental output location was reused, so these are report values and may include existing execution data. |
| ZIP entry and class-header inspection of the packaged Spring Boot JAR | Ten migration entries, application class major version 61 (Java 17), zero matching private evidence or production handoff entries. |
| Documentation whitespace, local links and credential/privacy checks | Targeted checks cover the two new files and the milestone's index row. Git ignore and Docker allowlist cover the private evidence root. Maven packages from the configured application resource root. |

Existing tests cover exact health, authentication denial, development switches under production/staging, CORS rejection, CSRF and cookie behavior, bearer access, error mapping, request limits and deployment configuration guards. Legacy SQLite importer execution and PostgreSQL integration/benchmark runs were outside this docs-only API review. Prior import benchmark and Render measurements are labeled historical in the handoff. No new live timing was measured. A previously verified Java 17 CI baseline at `49f4518b8d56064e6c2d5c3288b8893f9cf564b5` completed successfully during the earlier milestone. That SHA identifies the historical baseline. [Historical Backend CI](https://github.com/Khaire7031/Get-Job/actions/runs/46957988185)

## Acceptance matrix

| ID | Criterion | Status | Result and limitation |
| --- | --- | --- | --- |
| AC-01 | API mappings inspected | PASS | Source inventory and matrix agree. |
| AC-02 | Accurate frontend contract | PASS | Endpoints, wire shapes, validation and errors are source-traced. |
| AC-03 | Health contract preserved | PASS | Existing health tests passed. Historical deployed content type and body are documented. |
| AC-04 | Local proxy compatibility | PASS | Documented path/metadata requirements and inspected the existing health proxy config. Live Vite and authenticated browser behavior remain unverified. |
| AC-05 | Cloud proxy requirements | PASS | Ingress trust, headers, cookies, cache, limits, redirects and error checks documented. |
| AC-06 | Preserve CORS restrictions | PASS | Empty external allowlist and credentials disabled. Existing regression passed. |
| AC-07 | JWT contract | PASS | Grant, bearer, roles, expiry and memory handling documented. |
| AC-08 | Cookie and CSRF contract | PASS | Sizes and lifetimes are bounded by existing server settings. Paths, rotation, CSRF bootstrap and multiple Set-Cookie requirements documented. |
| AC-09 | Keep production health-only | PASS | Offline gate verifies source configuration. Effective live configuration remains a prior milestone gap. |
| AC-10 | Sensitive information protected | PASS | Reviewed checked-in response construction, projected public fields, document diff and JAR paths. Hosted browser and ingress remain unverified. |
| AC-11 | Error contract | PASS | MVC, security and hosting differences documented. |
| AC-12 | Retry and timeout recommendations | PASS | Bounded safe read retries and ambiguous write handling documented. |
| AC-13 | Future domain design | PASS | Relative paths and deployment-configured destinations. Effective ingress trust requires acceptance before auth. |
| AC-14 | Regression passes | PASS | 350 offline tests. |
| AC-15 | No unauthorized production operations | PASS | No live backend, provider, cloud configuration or database operations this milestone. |
| AC-16 | Competition evidence | PASS | Milestone entry and master index updated. No invented impact metrics. |
| AC-17 | Frontend handoff | PASS | Local handoff prepared. Next milestone execution remains separate. |
| AC-18 | Git publication verification | NOT VERIFIED | Owner approved separate integration publication. Record the actual remote result after pushing. |

## Publication and handoff

The changes for this milestone are the integration contract, this report and one master index entry. The index also has an existing pending DEPLOY-BE-002-C row. Isolate these entries when publishing and stage only the accepted milestone. On Commit deployments from approved pushes are permitted and GitHub Actions runs independently. Verify Actions and the Render deployment or skip event after publication. No private artifacts were needed beyond the existing ignored build outputs. No credentials, personal information, or raw logs were copied into evidence.

The handoff starts with same-origin relative health paths, exact direct GET/HEAD semantics and no SPA fallback. Keep cloud forwarding, authenticated browser tests, provider use, and production routing behind their separate gates. GJN-INT-002-B has not been started by this milestone.

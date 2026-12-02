# GJN-DEPLOY-BE-001 — Backend deployment readiness

## Baseline and decisions

Reviewed on 3 December 2026. Backend `main` was clean at `df732d3810881c4b0e9443ab9c70017b5ce26fa1`, tracking the local `origin/main` reference for `Khaire7031/Get-Job`. The sibling frontend remained clean on `main` at `868d12c7a5785b7d5fd39d79f5454a5d872ee703`. A one-command Git safe-directory setting permitted the read-only frontend comparison after the ownership check rejected the default invocation. No Git configuration was persisted.

The baseline used Spring Boot 4.2.0, Maven wrapper 3.10.1 and Java release 17. The old Dockerfile used a different Maven version, a shell launcher and the default runtime user. There was no CI workflow or Render Blueprint. Development imports a private properties file and enables Flyway. Production enforces external datasource credentials, verified TLS, Hibernate validation, disabled Flyway and the health-only gate. The ten Flyway migrations are preserved.

The owner selected Render/Neon, Stage A only, separate approval for publication or external activity, and the GJN-JOB-005 discovery gate. Codex chose to reuse the existing database guard, set the container's default profile to staging, leave auto-deploy off and document a separately run migration path. Codex selected bounded initial JVM and Tomcat settings for smoke tests. Resource impact remains an estimate.

## Work and traceability

| SDLC stage | Actual contribution |
| --- | --- |
| Understand / Plan | Mapped owner, operator, candidate and admin stories to observable checks. Read the repo policy and all seven task-relevant repository skill files manually. Native selection evidence was unavailable. |
| Design / Build | Prepared the health-only profile, dynamic port, secure database startup, Docker image definition and one-service Render blueprint. Documented Vercel integration, Neon isolation, operational and auth gates. |
| Test | Exercised the local Maven suite, synthetic importer regression, config checks and migration preservation. See the [acceptance matrix](../testing/backend-deployment-acceptance-plan.md). |
| Automate | Authored a least-privilege GitHub workflow with Java 17, tests, coverage, sensitive-path checks, YAML checks and Docker build/negative startup. Hosted execution awaits publication. |
| Deploy / Operate | Procedures prepared. Cloud deployment and live operation remain pending. |

## Local verification

| Command or check | Outcome |
| --- | --- |
| `git status --short -b`, `git rev-parse HEAD`, `git remote -v` | Verified baseline and local origin tracking. No publication attempted. |
| `mvnw.cmd verify -o -B -ntp` | First sandbox attempt could not resolve the wrapper cache. Retry with approved local cache access passed 350 tests with zero failures, errors or skips, created an executable JAR and generated coverage. Maven reported 1:39. Used installed Temurin 25.0.4.1 with release-17 compilation. |
| `mvnw.cmd clean verify -o -B -ntp` in a fresh scratch tree | Initial scratch run compiled both source sets, then reported 77 fixture lookup errors because the copy omitted the tracked synthetic PDF. Added the synthetic fixture. Clean retry passed all 350 tests with zero failures, errors or skips in 1:37. The changes add two staging datasource/configuration tests and one staging route gate test. |
| `Import-JobPosts.ps1 -Mode RegressionTest -EnvFile .env.example` | Initially hit a compiler cache-path access error. Retried with approved local access and process-scoped PowerShell execution policy. Passed 6 transaction/lock, 7 snapshot and 7 destination checks using fictional data and mocked JDBC. |
| `git diff HEAD --exit-code -- src/main/resources/db/migration` | V1–V10 match the baseline. The historical 33 PostgreSQL passes were not rerun. |
| JaCoCo XML from the clean retry | 1,999/2,074 lines (96.38%) and 1,070/1,197 branches (89.39%). Historical reported coverage was 96.38% line and 89.34% branch. Maven coverage configuration stayed the same. |
| Packaged JAR archive and startup check | 79,653,525 bytes (about 76 MiB). Confirmed class major 61 and included staging and migration resources. Entry names showed no env, private evidence, API fixture, test report or database files. Running with staging and DB settings removed exited 1 in 2.88 seconds with the expected missing-config diagnostic. This is failure-path duration. |
| Local YAML and publication review | Cached SnakeYAML 2.7 parsed both files. Blueprint service and environment values and CI read-only permissions matched. Checked 22 paths for whitespace, credential patterns and sensitive paths. Verified local documentation links, ignored evidence and the empty Git index. |

No Docker executable or Java 17 installation was available in the inspected environment. Java 17 runtime/container smoke, Render validation against a real workspace, peak memory, image size and cloud start-to-health remain open. The platform and recommended capacity are documented in the [runbook](../05-deploy/backend-deployment-runbook.md).

## Security, artifacts and owner gates

The prior Gmail OAuth incident remains unresolved pending owner evidence of rotation/revocation. A pre-existing tracked API fixture with a CV-like filename needs owner privacy review. It was not opened, changed or included in new evidence or Docker inputs. Stage A route, DB and production boundaries are documented in the [security review](../security/backend-deployment-security-review.md).

The private directory holds the original supplied prompt and a sanitized verification summary. No session export, human review, cloud log or live result was available. Private evidence is ignored by Git and excluded from Docker inputs and Maven resources. Earlier evidence records remain intact.

The intended publication is limited to the deployment Docker and Render files, CI workflow, profile/guard/config and tests, README and example environment comments, seven operator/design/security/QA documents, and the three evidence changes. Owner review and explicit staging, commit and push authorization are required. Proposed commit subject is `Prepare health-only Render staging for Spring Boot backend`. Verify the published ref and observe CI after authorization, then separately approve stage deployment, the Neon target and operations. [Case study](backend-deployment-case-study.md)

## Final publication review

On 3 December 2026 the owner conditionally authorized staging, committing, pushing and hosted CI verification. Publication stopped at the mandatory privacy gate. A minimal offline PDFBox check of a pre-existing tracked CV returned only boolean indicators. The fixture contained a matching identity and a non-placeholder contact detail, had no synthetic label, and differed from the known synthetic fixture. Treat it as personal information. Review replacing any references with the existing synthetic fixture and separately approve removal of the tracked PDF. Assess whether historical exposure requires separate remediation. The review made no changes to the PDF or history.

The 22-path set reconciled to nine modified and 13 added files, with nothing staged. Worktree whitespace, credential patterns, sensitive paths, ignored paths, the static Docker context allowlist and Flyway V1–V10 integrity passed. An initial whitespace check with Windows line-ending normalization disabled reported CRLF as trailing whitespace. The normal repository check passed. The frontend remained clean at its recorded SHA. Hash comparison of 135 inputs matched the clean-build snapshot, confirming the applicability of the 350 Maven tests, 96.38% line and 89.39% branch coverage. The prior 20 importer checks were reviewed. No rerun was needed for unchanged application and test inputs.

The Blueprint declares auto-deploy off. The effective setting on any existing connected Render service remains unverified. No implementation or evidence commit, push or hosted run occurred. Remote parity for a publication commit, Java 17 runtime, Docker build and live staging remain pending.

## Owner-approved privacy remediation

The owner confirmed the old CV is obsolete, explicitly authorized the specific removal and confirmed no Render backend service currently exists. Codex removed the approved fixture from the working tree and scanned for filename references. The API HTTP requests and Java tests already point to the existing fictional resume. Git ignores other PDFs and Word documents under the email fixture directory, and CI rejects them if tracked.

A path-only history check found the prior fixture commit reachable from the cached `origin/main`. The new deletion applies to the current tree. Historical objects and copies persist. No history rewrite, exposure search or provider operation was undertaken. Keep any decision about historical remediation under separate owner review.

The final clean `mvnw.cmd clean verify -o -B -ntp` run passed 350 tests with zero failures, errors or skips in 1:34 on Temurin 25 with release-17 compilation. Staging and production endpoint gate tests passed. JaCoCo generated 96.38% line and 89.39% branch coverage. Archive inspection confirmed class major 61, included the staging profile and found no sensitive or test entry names in the checked classes. The SQLite importer passed all 20 mocked regression checks. The intended set contains 24 paths, comprising the original 22, the resume ignore rule and the fixture deletion. The CI rule update is within the original 22. Local scans covered whitespace, credential patterns, sensitive paths, Docker build inputs, ignored evidence and immutable Flyway migrations. Hosted Java 17, Docker and deployment verification depend on the applicable later checks.

## Publication outcome

GitHub accepted the normal push of the 24-path implementation commit. A direct remote ref query matched local HEAD, and the published tree excluded the personal fixture while retaining the synthetic one. The initial staged review invoked Git's PDF text conversion. A follow-up check disabled text conversion and verified the binary deletion. No document content was saved to competition evidence. [Published implementation](https://github.com/Khaire7031/Get-Job/commit/a95b0c94843905a085cac717f320d413b181611f)

GitHub Actions run 46949667642 completed successfully for the exact implementation SHA. Its job confirmed Java 17 setup, Maven verification and packaging, the whitespace and sensitive-path checks, the repository Blueprint check, the Docker build and container rejection of missing configuration. The first anonymous artifact download returned HTTP 401. An authenticated read of the uploaded report verified 350 tests with zero failures, errors or skips and JaCoCo coverage of 96.29% line and 89.72% branch. The local Temurin 25 release-17 build reported 96.38% line and 89.39% branch. The difference was observed across the two environments. [Hosted CI run](https://github.com/Khaire7031/Get-Job/actions/runs/46949667642)

Render service creation, workspace-level Blueprint validation, approved Neon migration and live health verification remain for GJN-DEPLOY-BE-002.

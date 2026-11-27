# GJN-TEST-001 — Unit testing and API testing infrastructure

## Objective and baseline

Establish a database-free automated test suite and safe, separately organized
manual API fixtures before authentication work. The starting `main` working
tree was clean. GJN-DB-001 recorded **7 Maven tests in 19.622 s** and the
standalone importer baseline was **20 checks**. The two job-service tests
covered duplicate-constraint translation and the five configuration tests
covered database startup settings. The repository lacked MVC, template, Gmail,
and PostgreSQL-backed automated tests. The original HTTP fixtures shared a
concrete job UUID and included contact details outside reserved example
domains. See [GJN-DB-001](GJN-DB-001.md#final-review-remediation).

Spring Boot 4.2.0 resolves JUnit Jupiter 6.1.3, Mockito 5.24.0, AssertJ 3.27.7,
Spring Test 7.1.0, and the Boot Web MVC test module at 4.2.0. The dependency tree
confirmed these versions. JaCoCo 0.8.14 is the only new Maven plugin and uses
an agent before Surefire and HTML/XML reporting in `verify`. There are no
coverage gates or custom production code exclusions.

## Automated tests and isolation

| Class | Cases | Scenarios |
| --- | ---: | --- |
| `JobPostServiceTest` | 11 | Request mapping, repository-assigned UUID, status/timestamps, nullable and JSON-string fields, duplicate precheck, both preserved constraint checks, repository/serialization failures, lookup/missing UUID, empty and multi-result lists. |
| `EmailServiceTest` | 8 | Each missing OAuth setting, missing job, missing recipient, mocked Gmail failure and success. Decode the actual message to verify To, Cc, Reply-To, UTF-8 subject and HTML, candidate fields and optional links. |
| `EmailTemplateTest` | 2 | Subject and body, text and attribute escaping, every profile link, trimming, omitted fields and HTTP(S) filtering. |
| `JobPostControllerTest` | 8 | Creation, list, UUID lookup, missing/malformed UUID, malformed JSON, duplicates, current empty-body-object behavior, content types and strict equality of all 39 response fields. |
| `EmailControllerTest` | 6 | DTO binding and success, malformed JSON and UUID, current missing-job and empty-object behavior, generic send failure response. |
| `BaseControllerTest` | 1 | Plain-text health response. |
| `ProductionDatabaseEnvironmentTests` | 8 | Five preserved tests plus allowed/rejected timeout, conflicting settings, and isolated development import/precedence. |

The two cases from `GetJobNowApplicationTests` moved into `JobPostServiceTest`.
The importer suite remained under `tools/sqlite-migration/` without changes.

Service tests use Mockito and create no Spring context. The email service adds
a package-private Gmail factory seam and retains the public Spring constructor.
Credential validation occurs before factory invocation. Its production factory
still creates OAuth credentials, refreshes them when needed, and builds the
Gmail client. The tests always supply a mocked factory and mock the complete Gmail
send chain. Repository mocks never open JDBC connections. A mocked repository
assigning an ID covers service behavior only.

MockMvc uses isolated `@WebMvcTest` slices with mocked job and email services
and an explicit test profile and configuration location. Configuration tests
launch a minimal non-web context without database auto-configuration, replace
deployment variables with fictional settings, and stage the existing application
properties in a temporary directory. They assert the original development import
declaration, redirect it to a temporary fictional `.env`, and verify that both
file loading and deployment-variable precedence work. The real workspace
`.env` stays outside the suite.

## Manual HTTP fixtures and packaging

Root-level [api-tests](../../api-tests/README.md) contains job create, list,
lookup and negative requests, email send and negative requests, and a
read-only health check. The create file reuses its own named response UUID.
The guide documents cross-file environment variables, expected statuses,
record writes, and email side effects. The sanitized replacements retain all
payload fields and request shapes from the two removed files. The fixtures
use localhost defaults, reserved example domains and fictional IDs or runtime
placeholders.

The executable JAR scan found zero HTTP fixtures, private environment files,
local databases, backup artifacts or credential/token files matching the scoped
patterns. All six datasource and Gmail credential settings in packaged
application properties were environment placeholders. The Dockerfile already
copies only `pom.xml` and `src` to build, and only the JAR to runtime.
`.dockerignore` now excludes `api-tests/` from the build context. No Docker
image was built. No manual HTTP request ran. In particular, there was no Gmail
delivery, Neon access, or development database write.

## Verification and coverage

- `.\mvnw.cmd clean verify` completed in **51.788 s** with **44 tests, 0 failures,
  0 errors and 0 skips**. Final `.\mvnw.cmd -o clean verify` repeated the same
  result in **33.999 s** with an inherited production profile setting that the
  isolated test contexts overrode. Test and application compilation used Java
  release 17. The application entry class has classfile major version 61.
  Sampled entry classes in the resolved test libraries target major version
  61 or earlier.
- Maven Wrapper launched Maven 3.10.1 using the existing VS Code Temurin
  JDK 25.0.4.1. A Java 17 installation could not be located, so Java 17 runtime
  execution is unverified. `JAVA_HOME` and PATH were set only for verification
  processes. No JDK was installed. The initial sandboxed invocation could not
  read the JDK security configuration or launch the wrapper. The approved local
  invocation succeeded. Maven also reported nonfatal repository metadata 401s
  and JDK 25 diagnostic warnings.
- `.\tools\sqlite-migration\Import-JobPosts.ps1 -Mode RegressionTest` passed all
  **20 checks** in **3.55 s** of command wall time, comprising six transaction
  and lock, seven snapshot, and seven destination cases. The shell required
  process-scoped execution-policy bypass and an explicit unused `-EnvFile`
  value because the script's default parameter evaluated with an empty
  `$PSScriptRoot`. Regression mode does not read that parameter.
- The suite grew from **7 to 44** Maven tests, retaining the original seven
  cases. The importer count stayed at **20**. There is no previous JaCoCo
  baseline.
- `git status --short` and `git diff --stat` showed only milestone changes.
  `git diff --check` and the separate untracked-file whitespace scan passed.

| Scope | Line coverage | Branch coverage | Future line target |
| --- | ---: | ---: | ---: |
| Overall | 260/280 (92.86%) | 54/60 (90.00%) | 80% |
| Services combined | 184/198 (92.93%) | 29/32 (90.63%) | 90% |
| Job post service package | 64/64 (100%) | 8/10 (80%) | — |
| Email service package | 120/134 (89.55%) | 21/22 (95.45%) | — |
| Controllers | 25/25 (100%) | No counted branches | 85% |
| Configuration | 49/50 (98.00%) | 25/28 (89.29%) | 85% |

Coverage is from `target/site/jacoco/jacoco.xml`, with the report at
`target/site/jacoco/index.html`. Main uncovered code is application startup,
the real Gmail wiring and OAuth refresh, two job-creation exception branches,
the defensive null-job email branch, and three environment-guard branches.
PostgreSQL migration and transactional behavior require integration tests
regardless of line coverage.

## Follow-up validation and security findings

- Both POST handlers lack `@Valid`, and the request DTOs have no required-field
  constraints. Empty JSON objects reach services. Characterization tests
  document this behavior for the current milestone. Missing-job email requests
  currently return a generic 500.
- The service checks `hrEmail` for null and emptiness but accepts whitespace at
  that check. Candidate and recruiter values are concatenated into raw mail
  address headers without address or newline validation. This warrants a
  separately reviewed email-header validation change. The controller also
  prints exception stack traces before returning the generic error.
- Tested HTML text and attribute escaping works. The template filters optional
  links by an HTTP(S) prefix and does not parse or validate destinations. Its
  branded signature includes a remote image and is appended after the closing
  HTML tag. Review external image loading, link policy and HTML structure
  separately.
- The API still lacks a post URL length policy. A value exceeding the
  PostgreSQL index entry limit can fail at persistence time.

## Proposed PostgreSQL integration profile

Docker was unavailable on PATH. This milestone delivers a design only.
Boot 4.2.0 manages Testcontainers 2.0.5 and Maven Failsafe 3.6.1. The documented
PostgreSQL 2.x module is `org.testcontainers:testcontainers-postgresql`. The
repository already includes the PostgreSQL driver and Flyway PostgreSQL module.
Exact image startup, JDBC, Flyway, and Hibernate interoperability with
PostgreSQL 18 still require a Docker-backed run.
[Official Testcontainers PostgreSQL module](https://java.testcontainers.org/modules/databases/postgres/)

Introduce a `postgres-it` profile with profile-scoped test dependencies and
an additional test source directory such as `src/integration-test/java`.
Bind Failsafe's `integration-test` and `verify` goals for `*IT` classes only.
A future invocation would be `.\mvnw.cmd -Ppostgres-it verify`. Pin a tested
PostgreSQL 18 patch tag or image digest and use a disposable container with no
reused host data volume. Register the container JDBC URL and credentials
directly through test properties. Force an isolated config location, enable
Flyway and `ddl-auto=validate`, and use a mocked email service wherever a
full context loads it. The profile should fail clearly if Docker is absent.
Default Maven verification will continue without the profile.

Start from a clean schema for Flyway and Hibernate validation. Persist a job
and read it in a separate transaction to check UUIDs, text and nullable
columns. Insert two rows with null URLs, verify duplicate non-null URLs are
blocked by the real constraint, and verify the existing duplicate HTTP
response. Coordinate two writers with bounded synchronization to demonstrate
one commit and one conflict. Assert transaction rollback with a deliberately
failed transaction and verify row counts independently afterward. H2 and Neon
are outside this design.

## Files and review

- Updated `pom.xml`, `.dockerignore`, `README.md`, `EmailService.java`, and
  `ProductionDatabaseEnvironmentTests.java`.
- Added the six service, template and controller test classes above.
  Removed the obsolete `GetJobNowApplicationTests.java`.
- Added `api-tests/README.md` and seven HTTP files across `job-posts/`,
  `email/`, and `health/`. Removed `src/Create-Job-post.http` and
  `src/test/java/com/pdk/job/test-api.http`.
- Added this evidence report. The importer and production API behavior were
  preserved.

Human review should confirm the characterization cases, rerun on a Java 17
runtime, and verify the optional profile on a Docker-capable machine before
adopting PostgreSQL-specific results. Suggested commit sequence:

1. `test: add isolated service and MVC regression coverage`
2. `build: report JaCoCo coverage during Maven verify`
3. `test: relocate sanitized REST Client fixtures`
4. `docs: record GJN-TEST-001 verification and integration plan`

## Final quality, security and test review

### Independent verification

On 27 November 2026, `.\mvnw.cmd clean verify` succeeded in **44.133 s**.
Surefire recorded **44 tests, 0 failures, 0 errors and 0 skips** across the
seven classes listed above. The existing importer command passed all **20
checks** in **3.807 s** of command wall time with a process-scoped PowerShell
execution policy. No importer code or fixture changes were made.

Maven Wrapper and Surefire both used Temurin **25.0.4.1** with Maven **3.10.1**.
Application and test compilation both reported `release 17`. The resolved
test versions in the new Surefire classpath match the dependency tree.
Representative Boot MVC, Spring Test, and JUnit classes are classfile major
61, and Mockito and AssertJ samples are earlier. No existing JDK 17 was
located in the searched installation paths. Java 17 runtime verification
remains pending. Docker was unavailable on PATH.

The Maven log showed JaCoCo's agent before Surefire and the report goal after
packaging in `verify`. Both reports exist. The review reproduced all counters
in the coverage table above, including **260/280 lines** and **54/60 branches**.
Controllers have zero JaCoCo-counted branches. The POM adds no exclusions,
and the standalone importer is outside the application coverage calculation.
The remaining branches include SQL-state and exception-type handling in
`JobPostService.createJobPost`, the defensive null-job return in
`EmailService.sendApplicationEmail`, missing and non-enumerable environment
sources in `ProductionDatabaseEnvironment.postProcessEnvironment`, and the non-string
value path in its `required` helper. The main uncovered
methods are `GetJobNowApplication.main` and the live Gmail client factory.

### Review checks

- Reviewed all seven tests, including the two moved constraint cases. Fixed
  inputs, per-test mocks and JUnit-managed temporary directories keep cases
  independent. Assertions cover observable behavior and relevant collaborator
  interactions. The strict JSON expectation contains 39 keys and verifies
  field names, nulls, JSON strings and timestamps. It verifies the MVC contract
  using a controlled response, while service tests cover mapping and the future
  PostgreSQL suite will cover actual persistence. No coverage-only tests were
  found. Mocked serialization and Gmail request stages serve distinct failures.
- The public Spring constructor is explicitly selected and injects the same
  three settings. The original blank-setting checks still precede client
  creation, and the production factory still refreshes OAuth credentials and
  configures Gmail. The package-private seam exposes no external configuration
  or endpoint. Successful unit assertions decode the captured raw MIME bytes
  and check the actual To, Cc, Reply-To, subject and HTML. Mocks prevent OAuth
  and Gmail requests. The header finding below was established by source
  analysis only. Live provider parsing or delivery was not exercised.
- MVC slices use their own profile and config location, and the configuration
  suite stages the checked-in property files with the import redirected to a
  fictional temporary file. The latter replaces the inherited OS environment
  source. The recorded offline run with an inherited production profile passed.
  There is no datasource auto-configuration in these contexts and no dependency
  on Docker, Neon, a workspace environment file, or a pre-existing record.
  Scoped scans of new changes and Surefire XML found no credential markers
  from the checked patterns.
- Statically checked all **7 HTTP files and 14 unique named requests** against
  controller routes, DTO fields and documented REST Client syntax. The old
  create and email payload keys were preserved, and neither old UUID occurrence
  was carried over into `api-tests/`. Both originals were absent at the start
  of review but were present again and matched HEAD at the final status check.
  The same-file response reference and cross-file environment
  instructions follow REST Client's documented scope. No requests were executed
  through the extension. The email negatives carry the same isolation
  prerequisite as other email requests, including the well-formed UUID case
  that could reach Gmail if it unexpectedly matches a job.
  [REST Client variables and request syntax](https://github.com/Huachao/vscode-restclient#variables)
- The JAR contains no HTTP fixtures, project test classes, coverage data or
  scoped sensitive filenames. All six packaged datasource and OAuth settings
  use placeholders. The Docker context excludes `api-tests/`, and Git ignores
  `target/`. No generated reports or temporary test configuration are tracked.
  Reviewed tracked changes and all intended untracked files. Git status and
  diff stat were inspected and both tracked and untracked whitespace checks
  passed. No changes were staged.
- The proposed PostgreSQL profile uses a disposable container and remains
  unimplemented. During implementation, require the container to start and
  supply its JDBC settings before starting Spring. Assert that the effective
  datasource uses those exact settings so inherited properties cannot route
  tests to Neon. No Docker or PostgreSQL integration result is claimed.

### Classified findings

No Critical finding or new production code regression was identified. The
restored legacy HTTP files block closure of the fixture relocation. The
High application finding warrants separate remediation before exposing
credentialed email delivery.

| Severity and origin | Location and impact | Recommended remediation | Blocks GJN-TEST-001 | GJN-VAL-001 |
| --- | --- | --- | --- | --- |
| Medium, workspace state changed during review | [src/Create-Job-post.http, line 2](../../src/Create-Job-post.http#L2) and [test-api.http, line 5](../../src/test/java/com/pdk/job/test-api.http#L5). Both legacy files reappeared unchanged from HEAD. The working tree retains duplicate requests, contact-like fixture values, and a concrete shared UUID. Because the Docker build copies `src/`, the legacy fixtures also remain eligible for the build context even though the JAR scan passed. | Confirm the restoration was unintended and approve reinstating the two deletions. The sanitized replacements retain the useful requests. | Yes | No |
| High, pre-existing application | [EmailService.java, lines 84 and 95–98](../../src/main/java/com/pdk/job/service/EmailService/EmailService.java#L84), [JobPostService.java, line 83](../../src/main/java/com/pdk/job/service/JobPostService/JobPostService.java#L83). Stored `hrEmail` enters To, and request `candidateEmail` enters Cc and Reply-To. Embedded CR/LF survives concatenation and Base64, so it can change raw header boundaries. Additional recipients or modified headers are possible if the configured provider accepts the message. | Reject CR/LF and other control characters at the service boundary, parse each value as a single mailbox, and use a structured MIME builder. Cover both the stored and direct request inputs with offline regression tests. | No | Yes |
| Medium, pre-existing application | [JobPostController.java, line 28](../../src/main/java/com/pdk/job/controller/JobPostController.java#L28), [EmailController.java, lines 22–32](../../src/main/java/com/pdk/job/controller/EmailController.java#L22), [EmailService.java, line 84](../../src/main/java/com/pdk/job/service/EmailService/EmailService.java#L84). Required fields are unenforced, empty objects reach services, whitespace passes the recipient gate, and the missing-job case returns a generic 500. Raw exception printing can expose diagnostic details in application logs. | Define field constraints and invalid-input/not-found responses, reject blank recipients, and use controlled logging for expected errors. Update characterization tests when the contract changes. | No | Yes |
| Low, test assertion gap | [ProductionDatabaseEnvironmentTests.java, lines 71–114](../../src/test/java/com/pdk/job/config/ProductionDatabaseEnvironmentTests.java#L71). Multiple negative checks assert only `IllegalStateException`. An unrelated startup failure of the same type could satisfy them. | Assert the corresponding guard message or cause for each failure. Keep the successful startup cases. | No | No |
| Low, test assertion gap | [JobPostServiceTest.java, line 33](../../src/test/java/com/pdk/job/service/JobPostService/JobPostServiceTest.java#L33). The populated DTO tests representative mappings. The strict response test cannot detect a dropped assignment to another optional field because it receives a mocked service result. | Add a fully populated mapping assertion or cover the remaining fields through the PostgreSQL round trip. | No | No |
| Low, test assertion gap | [EmailServiceTest.java, lines 95–105](../../src/test/java/com/pdk/job/service/EmailService/EmailServiceTest.java#L95). The MIME check verifies expected header values but would allow an extra destination header. | Assert destination header uniqueness and absence of unexpected recipient headers alongside the validation regressions. | No | Yes |
| Low, manual fixture safety | [email/negative-tests.http, lines 3–4 and 22–24](../../api-tests/email/negative-tests.http#L22). The file and guide warn about delivery. A reader running the valid-UUID case in isolation could miss the file header and hit an existing job on a configured application. | Repeat the mock-or-disable-Gmail prerequisite next to that request. | No | No |

### Historical privacy findings

| Severity and origin | Location and impact | Recommended remediation | Blocks GJN-TEST-001 | GJN-VAL-001 |
| --- | --- | --- | --- | --- |
| Medium, historical fixture data | `526de79:src/Create-Job-post.http` lines 2, 81 and 107, and `526de79:src/test/java/com/pdk/job/test-api.http` lines 5, 7 and 8. Reachable history retains contact-like fields and a shared job identifier. Real ownership and migrated-record identity are unverified. | Have the repository owner confirm provenance and assess whether history cleanup is warranted. The replacement fixtures contain fictional values. | No | No |
| High if still active, prior credential exposure | [GJN-SEC-001, lines 82–88](GJN-SEC-001.md#remaining-risks-and-human-review) records earlier OAuth exposure and outstanding human rotation/revocation checks. A scoped review of current reachable application configuration versions found no historical OAuth literals. The one literal datasource URL found was local SQLite. Live status cannot be inferred from this scan. | Confirm revocation of the old refresh token and rotation of the exposed OAuth client secret. Review remote history scope separately as needed. | No | No |

Human approval is required before staging, committing, or pushing. Keep the
four commit boundaries above and include this review in the evidence commit.
Production code, tests and fixtures were left untouched during review.

## Final remediation and verification

The repository owner approved reinstating the two legacy fixture deletions
and publishing the milestone. Before deletion, both files were confirmed
unchanged from HEAD, and the replacements were checked for the original
request shapes and payload fields. After deletion, Git reported both tracked
deletions. All seven replacement HTTP files remained, with no legacy
duplicates elsewhere in the project. Local Git activity did not establish
why the original files reappeared during review.

- `.\mvnw.cmd clean verify` passed **44 tests in 44.926 s**, with zero
  failures, errors or skips. Maven 3.10.1 ran on Temurin **25.0.4.1** and
  compiled application and test sources with **release 17**. Java 17 runtime
  execution remains unverified.
- `.\tools\sqlite-migration\Import-JobPosts.ps1 -Mode RegressionTest` passed
  all **20 checks** in **5.277 s** of command wall time under a process-scoped
  PowerShell execution policy.
- JaCoCo generated HTML and XML with **260/280 lines (92.86%)** and
  **54/60 branches (90.00%)**. All package counters matched the table above.
- The changed and untracked file scan found no credential-pattern candidates
  or private artifacts. The replacement HTTP files use only localhost and
  example-domain hosts. The packaged JAR contained no HTTP fixtures, project
  tests, database files, private configuration, logs or coverage artifacts
  matching the scan. All six datasource and OAuth settings were placeholders.
  `api-tests/` remained excluded from the Docker build context. No live Gmail,
  OAuth or Neon requests were made, and no development or production records
  were accessed or modified.
- The historical privacy findings above remain separate. The deletions remove
  the legacy fixtures from the current tree. Earlier versions remain in
  existing Git history. The scan did not establish that a previously exposed
  credential is active. Revocation and rotation status still requires owner
  confirmation.

The proposed PostgreSQL 18 Testcontainers profile remains unimplemented and
unverified. Docker was unavailable. The four approved logical commit
boundaries above apply as written.

### GJN-VAL-001 — API Validation and Email Security

The following application findings remain unresolved:

- Prevent MIME header injection by rejecting CR/LF and other control
  characters, validating each address as a single mailbox, and constructing
  messages through a structured MIME builder. Strengthen offline MIME
  assertions to verify header uniqueness and reject unexpected destination
  headers.
- Add required-field DTO constraints and apply MVC request validation. Define
  handling for empty request objects and reject whitespace-only recipients.
- Return consistent API errors, including an explicit missing-job response
  from the email endpoint.

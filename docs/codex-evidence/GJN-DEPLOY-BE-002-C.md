# GJN-DEPLOY-BE-002-C — Live backend verification and security acceptance

**Partially complete.** Public HTTPS and the sampled health-only controls passed. Live write-route acceptance remains blocked pending evidence of the deployed release and effective production configuration. The owner approved publishing the local changes with those checks outstanding.

## Scope and requirements

| Role | User story | Evidence and criteria |
| --- | --- | --- |
| Business owner | I can confirm the low-cost service is reachable and review its limits before opening features. | Public health, operational review and release gates (AC-01–05, AC-15, AC-19) |
| Developer and DevOps | I can reproduce the intended configuration and correlate the live instance with a reviewed build. | Source preflight, startup timeline, provider checklist and GitHub CI (AC-12–13, AC-16, AC-18) |
| Candidate and security reviewer | I can reach health over verified HTTPS while unreleased candidate, recruiter and admin functionality stays gated. | Route matrix and response inspection (AC-05–11, AC-14) |
| QA and competition reviewer | I can trace observations and owner decisions without seeing private material. | Commands and measurements, acceptance matrix, privacy checks and publication status (AC-14–20) |

Codex manually applied the requirements analysis, QA verification, defensive security review, competition evidence and Git publication repository skills. This milestone covered read-only source and Git review, bounded public HTTP checks, troubleshooting reconstruction and evidence writing. The owner chose the deployment target and manually created and configured the service. The owner supplied the deployment observations below. The prior troubleshooting guidance is part of the supplied record. Independent attribution for any separate ChatGPT planning session was unavailable.

## Preflight and effective configuration

The intended architecture is React/TypeScript/Vite on Vercel, Java 17 Spring Boot on a Render Free Docker web service, and the existing Neon PostgreSQL 18 production branch. The repository uses Temurin 17 JDK/JRE and container UID/GID 10001, injects `PORT` with fallback 3000, and defaults the image and Blueprint to `staging`. The manual service must select `production`. The datasource guard requires process environment `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`, verified PostgreSQL JDBC TLS and the Java trust store. It forces Hibernate `validate`, Flyway off and Flyway clean disabled. The prior owner-approved production database milestone verified V1–V10 and a runtime login with CONNECT, schema USAGE, default read-only transactions and no table privileges, CREATE, ownership or admin grants. TEMP was inherited through PUBLIC. [Production database evidence](GJN-DEPLOY-BE-002-A.md)

The stateless endpoint gate permits GET and HEAD `/health` and denies other anonymous requests in production. The token, registration, recovery and Google feature configuration requires the development profile. The production gate disables CSRF and has no cookie-authenticated routes. Its CORS policy accepts no external origins and disables credentialed CORS. The Blueprint declares Docker, Free, main, `/health` and the On Commit trigger. The manually created service's settings, deployed SHA, effective profile, database identity, runtime role, secret presence, startup validation detail and resource metrics remain unconfirmed. Both staging and production have the same public health gate.

## Owner-reported deployment timeline

1. The first start stopped at the JDBC URL validation error. The owner changed from a different Neon endpoint and a URL with an extra timeout parameter to the exact preverified production JDBC URL. The reviewed validator uses a full match with an exact query suffix, so an additional JDBC query parameter is rejected by this version. The owner changed both URL aspects. The supplied log cannot isolate the complete cause of the initial failure or establish the deployed SHA.
2. The second start selected staging and attempted the development database role. Tomcat initialized on port 10000, then Hibernate could not connect because PostgreSQL rejected login with SQLSTATE 28P01. The owner aligned the profile and credentials with the production handoff and used the documented Windows owner-only DPAPI clipboard transfer. Codex did not open the handoff or password.
3. On 2026-12-02 at 20:19:55.556 UTC Tomcat started on port 10000. At 20:19:56.355 UTC Spring reported **95.893 s** application startup and **105.424 s** process runtime. Render reported the service live, and the owner saw the expected health text. These are owner observations. Startup would require successful database connection and schema validation under the reviewed settings. The fixed health response performs no database query.

## Public HTTP evidence

All timestamps below are UTC on 2026-12-02 (2026-12-03 IST). Budget consumed was 14 public HTTP responses, one sandbox connection failure and one locally rejected HEAD invocation. Requests were sequential, with no retries configured, no credentials, and no redirect following. The first request allowed 150 s overall and 15 s to connect. The remainder allowed 20 s overall and 10 s to connect. Method handling used `--head` for HEAD and `--request OPTIONS` for OPTIONS.

```powershell
curl.exe -q -sS --connect-timeout 15 --max-time 150 -i -w '\ncode=%{http_code} dns=%{time_namelookup} connect=%{time_connect} tls=%{time_appconnect} ttfb=%{time_starttransfer} total=%{time_total} verify=%{ssl_verify_result}\n' 'https://get-job-gm3j.onrender.com/health'
# Batch template. Use the method flags and URL shown in the tables.
curl.exe -q -sS --connect-timeout 10 --max-time 20 --max-filesize 16384 -i @flags -w '\nmetrics: %{http_code} %{time_namelookup} %{time_connect} %{time_appconnect} %{time_starttransfer} %{time_total} %{ssl_verify_result} %{size_download}\n' $url
```

The first sandbox attempt failed before TCP at 20:27:17.866 (curl 7, 0.057877 s, no HTTP status). The approved network retry reached the service with ordinary certificate and hostname validation. The first HEAD batch entry was rejected by curl locally after PowerShell passed the method flags with the wrong argument shape. The retry explicitly supplied `--head` and completed.

| UTC start | Request | HTTP | DNS s | TCP s | TLS s | TTFB s | Total s |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 20:27:27.673 | HTTPS GET health | 200 | .027082 | .036818 | .193437 | .976408 | .976840 |
| 20:27:53.911 | HTTPS GET health | 200 | .054255 | .063165 | .108931 | .360093 | .360173 |
| 20:27:54.428 | HTTPS GET health | 200 | .029898 | .039216 | .089425 | .358264 | .358364 |
| 20:27:55.047 | HTTP GET health | 301 | .026800 | .039411 | — | .654539 | .654640 |
| 20:28:10.916 | HTTPS HEAD health | 200 | .036566 | .048465 | .082387 | .335184 | .335362 |

Curl timings are cumulative from request start. GET returned exactly the 33-byte text `Welcome to GetJobNow Application!`. HEAD downloaded zero bytes. The plain HTTP response pointed to the identical HTTPS path. HTTPS certificate verification completed successfully. Health returned `text/plain;charset=UTF-8`, no-store caching, `nosniff`, framing denial and `Vary` for CORS inputs. The first GET reported dynamic edge cache status. No HSTS header appeared in the sampled health output. Two follow-up GETs provide an observed warm baseline of 358–360 ms. No independent cold-start sample was established.

## Security verification matrix

| Route and method | Expected | Actual UTC start / total | Outcome |
| --- | --- | --- | --- |
| GET `/api/job-posts` | 401 | 20:27:55.763 / .804620 s | 401 |
| GET `/api/job-posts/0` | 401 | 20:27:56.616 / .320337 s | 401 |
| GET `/api/admin/job-posts` | 401 | 20:27:57.013 / .340006 s | 401 |
| GET `/api/auth/me` | 401 | 20:27:57.417 / .312663 s | 401 |
| GET `/api/auth/csrf` | 401 | 20:27:57.778 / .331260 s | 401 |
| GET `/actuator/health` | 401 at security gate | 20:27:58.163 / .420788 s | 401. Actuator is absent from the reviewed build. |
| GET `/verification-unmapped` | 401 at security gate | 20:27:58.695 / .296712 s | 401 |
| OPTIONS `/health` without Origin | 401 at security gate | 20:27:59.038 / .303466 s | 401 |
| OPTIONS `/health`, Origin `https://untrusted.invalid`, requested method GET | 403, no CORS allow headers | 20:27:59.397 / .869171 s | 403, fixed CORS denial and no allow headers |
| Job creation, update, deletion, status change, import and preview, reviewed public content updates | Production gate denies before controller | Source review only | BLOCKED for live methods |
| Multipart application mail POST | Production gate denies before controller | Source review only | BLOCKED for live method |
| Registration, OTP verification/resend, login, refresh, logout, Google sign-in/attempt/link, password recovery/OTP/reset POSTs | Production gate denies before controller | Source review only | BLOCKED for live methods |

Every sampled 401 returned the same generic 91-byte `authentication_required` problem with a Bearer challenge and no-store. Inspected HTTPS responses included no business or recruiter data, credentials, tokens, cookies, stack traces or database details. Production source denies write methods before controller execution. Live build and profile identity are unavailable, so no write request was submitted, including bodyless Google attempt, refresh and logout routes.

## Acceptance matrix

| ID | Requirement | Verification method | Expected result | Actual result | Status | Evidence reference | Remaining limitation |
| --- | --- | --- | --- | --- | --- | --- | --- |
| AC-01 | Live HTTPS | Direct curl | HTTPS response | 200 | PASS | Public HTTP | Point in time |
| AC-02 | Health status | GET | 200 | 200 on three GETs | PASS | Public HTTP | Fixed liveness response |
| AC-03 | Health body | Text and size | Exact literal | Matching 33 bytes | PASS | Public HTTP | No DB query |
| AC-04 | HEAD behavior | HEAD | 200, empty body | 200, zero bytes | PASS | Public HTTP | One sample |
| AC-05 | TLS identity | Default curl verification | Valid certificate and hostname | Normal verification succeeded | PASS | Public HTTP | Public edge TLS |
| AC-06 | Job APIs closed | GET and source review | Denied | List and detail 401, writes reviewed in source | PASS | Security matrix | Denial demonstrated for discovery and detail. Write coverage outstanding. |
| AC-07 | Admin APIs closed | GET and source review | Denied | List 401, writes and import reviewed in source | BLOCKED | Security matrix | Live write gate not independently exercised |
| AC-08 | Application mail disabled | Source review | Denied before controller | Source gate only | BLOCKED | Security matrix | Effective build/profile needed |
| AC-09 | Auth and recovery disabled | GET and source review | Denied | Me and CSRF 401, POSTs reviewed in source | BLOCKED | Security matrix | Effective build/profile needed for POST acceptance |
| AC-10 | Untrusted origin denied | OPTIONS preflight | 403, no allow headers | As expected | PASS | Security matrix | One origin and request method |
| AC-11 | No sensitive responses | Known body, header and size checks | No details or cookies | Generic sampled responses | PASS | Public HTTP and security matrix | Tested HTTPS responses |
| AC-12 | Effective profile | Provider startup/settings evidence | Confirmed or explicit gap | Production expected, unconfirmed | NOT VERIFIED | Provider checklist | Staging also matches observed gate |
| AC-13 | Runtime DB settings | Masked control-plane comparison | Confirmed or explicit gap | Expected prior verified role, effective identity unconfirmed | NOT VERIFIED | Provider checklist and Phase A | No production connection initiated |
| AC-14 | No production change | Action review | Read-only public verification | No cloud or database changes | PASS | Scope and commands | Ordinary request telemetry may be recorded by host |
| AC-15 | Separate timing measures | Owner log and curl | Distinct startup and HTTP | Both captured | PASS | Timeline and public HTTP | Cold start unobserved |
| AC-16 | Accurate troubleshooting | Owner timeline and validator | Preserve both failures and correction | Recorded with attribution | PASS | Deployment timeline | Full logs unavailable |
| AC-17 | Evidence privacy | Diff and path review | Sanitized public changes | Documentation reviewed with credential and PII checks | PASS | Publication and privacy | No staged review yet |
| AC-18 | CI and publication | Git and GitHub API | Parity and identified CI | Baseline parity and successful CI verified | NOT VERIFIED | Publication and privacy | New commit, push and CI pending |
| AC-19 | Readiness gates | Operational review | Document remaining work | Gates listed | PASS | Operational review | Activation separately gated |
| AC-20 | Backend clean and frontend work preserved | Git status in both | Backend clean after both commits and frontend changes preserved | Frontend has pending work, and backend changes are scoped to these milestones | NOT VERIFIED | Publication and privacy | Final status pending |

## Provider checklist before publication

- Render Settings screenshot showing the service name, linked repository and branch, Docker runtime, Free plan, `/health` check and the current Auto-Deploy mode if available. Mask account, workspace and service IDs.
- Render deploy event showing the running Git SHA and successful deploy. Supply the sanitized startup segment containing active profile, port and Hibernate initialization/validation outcome. Mask database host, identifiers and connection strings.
- Mask values for all secret environment rows. Supply a separate owner attestation that `DB_URL` matches the pinned production endpoint and JDBC options, `DB_USERNAME` matches the approved production runtime role, and `DB_PASSWORD` is set. Show the non-secret active profile and the presence of the three keys. Keep secret values and the handoff files private.
- If already available, supply the memory and CPU charts for deployment and the smoke-check window with private metadata masked. Mark missing metrics unavailable.

No authorized Render provider connector or dashboard evidence was available in this run. On 2026-12-03 the owner selected On Commit and accepted that Render can begin before GitHub Actions completes. The Blueprint and CI assertion use `commit`. The Dashboard mode remains unverified. The outstanding SHA, production startup and database attestation do not block publication or local development. See the [release strategy](../05-deploy/render-deployment-guide.md). The local Blueprint cannot establish the manually created service's setting.

## Operational review and readiness

Render documents idle spin-down after 15 minutes and loss of local files on spin-down, restart or redeploy. Preserve PostgreSQL as the system of record and treat the container filesystem as temporary. Vercel caps external proxied requests at 120 s. The owner-observed Spring startup alone was about 96 s. Later authentication could approach the proxy deadline when framework startup, Neon wakeup and overhead coincide. Render Free is suitable for this limited verification. Peak memory, CPU, concurrent capacity, shutdown timing, application recovery behavior and independent cold-start latency are unavailable. [Render Free](https://render.com/docs/free) · [Vercel limits](https://vercel.com/docs/limits)

The image configures 64 MiB initial and 192 MiB max heap, 512 KiB target stacks, Serial GC, two visible processors and exit on JVM OOM. Hikari allows four connections, zero minimum idle, a 30 s acquisition timeout and a 15 s JDBC connection timeout. Only the staging properties explicitly set graceful shutdown and a 15 s shutdown phase timeout. Production uses framework defaults absent an override. Effective host options and shutdown behavior remain unmeasured.

1. Correlate each approved push with GitHub Actions, the Render deploy or skip event, the running SHA and health verification. Use the last verified schema-compatible artifact for a separately approved rollback. Free rollback choices are limited, and a code rollback cannot recover database data. Establish and rehearse the Neon recovery procedure separately. [Operations runbook](../05-deploy/backend-deployment-runbook.md) · [Neon recovery](../05-deploy/neon-staging-and-migration-guide.md)
2. Before public authentication, measure cold/warm browser paths and capacity under approved isolation. Plan bounded monitoring of HTTP availability, startup, CPU/RSS and database readiness without keeping the Free service awake. The fixed endpoint covers reachability.
3. Keep managed secrets and migration credentials separated. Require the browser, proxy, auth, provider, privacy and abuse gates before feature activation. The recommended next milestone is GJN-INT-002, Frontend and Backend Integration, under separate scope. [Production readiness](../security/authentication-production-readiness.md)

## Publication and privacy

For the On Commit update, Codex verified that the Blueprint and CI assertion differed from the prior revision only in the trigger value. Cached Maven 3.10.1 ran `ProductionEndpointGateTest` and `ProductionDatabaseEnvironmentTests` offline on Java 25.0.4.1. All 11 tests passed, with no failures, errors or skips. Coverage collection was disabled for this targeted run. No live write requests or provider configuration changes were made.

Backend local HEAD, cached origin/main, live `git ls-remote --exit-code origin refs/heads/main` and GitHub commits API all matched `49f4518b8d56064e6c2d5c3288b8893f9cf564b5`. The Actions API returned Backend CI completed with success on that SHA, run 46957988185. Initial sandbox GitHub requests failed to connect and the approved network retry succeeded. The frontend was clean on main at `868d12c7a5785b7d5fd39d79f5454a5d872ee703` after a command-scoped Git ownership exception for the known sibling repo. No global Git configuration was changed. The targeted offline Maven wrapper command did not start Maven in the sandbox, so no local pass is claimed. [Verified baseline commit](https://github.com/Khaire7031/Get-Job/commit/49f4518b8d56064e6c2d5c3288b8893f9cf564b5) · [Verified baseline CI](https://github.com/Khaire7031/Get-Job/actions/runs/46957988185)

The private evidence root is Git-ignored and outside Docker's build-input allowlist and Maven's resource roots. A path-only listing of the existing local JAR had zero private evidence or production handoff matches. No new raw logs, provider details, prompt, session reference or credentials were stored. The public artifact is this milestone report with the case study, evidence index, acceptance plan and readiness cross-references. This work covers review, verification and evidence. Cloud deployment was an owner action. No new measurements of productivity, cost savings or user outcomes were made.

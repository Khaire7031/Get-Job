# From Local Spring Boot Application to Secure Cloud Deployment Readiness

## Simplifying Cloud Deployment Through Human-Guided Codex Engineering

The first architecture used a dedicated staging branch to isolate schema changes and smoke tests. The owner selected the existing Neon production branch for the initial health-only service to avoid another environment and keep the MVP simpler. Using production removes that isolation for operational mistakes. The controls retained include branch-ID and direct endpoint pinning, verified TLS, read-only catalog inspection, minimum runtime privileges and separate approval for migrations, recovery and deployment. The existing disposable integration workflow remains scoped to its own branch. The [production database milestone](GJN-DEPLOY-BE-002-A.md) records the actual inspection and any remaining gates.

After the owner approved the exact changes, Codex verified the historical recovery position with a timestamped schema read. Flyway applied ten migrations in 63.316 seconds and verified the release checksums. The first runtime role transaction rolled back when Neon rejected the client-generated SCRAM verifier. Codex confirmed the actual state and used Neon's supported setup while login remained disabled. The resulting role passed effective-grant and verified-TLS checks, then started the health-only application in a loopback smoke test. Render service creation and hosted acceptance remain separately gated.

Get Job Now had a live Vercel frontend and a locally verified Spring Boot API. A deployable backend was the next dependency for real browser authentication. The owner limited this milestone to Stage A infrastructure preparation and kept discovery, candidate data and provider traffic behind separate gates.

Render Free provides a Git-backed Docker web service with managed HTTPS and health checks. Neon remains the PostgreSQL provider. A paid always-on tier would offer more predictable capacity. Function-based hosting would require reviewing the Java startup, database pool and multipart limits, while a self-managed VM would add system operations. The chosen plan targets basic staging verification and leaves the workload decision open until peak memory and latency are measured.

Codex traced the profile and security wiring, reused the production database guard for a separate health-only staging profile, prepared an unprivileged Docker runtime and drafted CI and operator procedures. The release workflow keeps migration privileges on a separately approved owner-run path. This is important both for safety and because Render Free lacks a pre-deploy command. Git publication and cloud operations depend on owner review.

The local verification checks the same health and denial surface for both gated profiles and tests DB configuration and startup safety with fictional inputs. The 350-test repository build and 20 importer checks verify regression across authentication, jobs, bulk import and mail validation. Container performance and live routing remain measurements for a later milestone. No productivity or availability gain was measured. [Milestone evidence](GJN-DEPLOY-BE-001.md) · [Acceptance plan](../testing/backend-deployment-acceptance-plan.md)

The next demonstration should pair the reviewed commit and GitHub CI output with a separately approved staging deployment. A reviewer can see the first passing health check, a direct denied discovery request, and a sanitized database history and cold-start record when those results exist.

## Preventing Personal Information Exposure During Cloud Deployment

During the publication review, Codex identified an older tracked CV by inspecting the API fixture inventory. A minimal offline review returned only indicators of personal content. Publication paused until the owner confirmed that the file was obsolete and explicitly approved its removal. The owner also confirmed that no Render service existed for the backend.

The worktree remediation removes the older CV and retains the approved synthetic resume already used by the HTTP fixtures and automated tests. A reference scan found no callers to update. Git ignore rules and hosted CI now guard against accidentally adding another PDF or Word document in the email fixture directory. The case study and verification summary contain no document content.

A path-only history check confirmed the fixture was reachable from the previous published main branch. The clean regression passed 350 Maven tests and 20 importer checks. The normal push was verified against GitHub's `main` ref. Historical Git objects, earlier clones and other copies can still contain the file. History remediation requires a separate owner decision. [Published implementation](https://github.com/Khaire7031/Get-Job/commit/a95b0c94843905a085cac717f320d413b181611f) · [Milestone record](GJN-DEPLOY-BE-001.md)

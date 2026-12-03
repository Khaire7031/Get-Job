# Stage A acceptance and traceability

The live production-backed smoke evidence, measured request budget and remaining provider and write-route checks are recorded in [GJN-DEPLOY-BE-002-C](../codex-evidence/GJN-DEPLOY-BE-002-C.md). Confirm the deployed release and its production guard before sending a write-method denial probe. After an approved push, verify Actions, the Render deployment or skip event, the running SHA, and health acceptance.

The local disposable checks below remain applicable in isolation. For the production-backed Render smoke test, use the owner-approved `production` profile and restricted runtime role. Production acceptance is limited to approved health and denial checks. Leave synthetic data, wrong-schema and unreachable-database scenarios on disposable infrastructure. [Production preparation](../codex-evidence/GJN-DEPLOY-BE-002-A.md)

| Story and acceptance criterion | Verification and evidence |
| --- | --- |
| Owner can deploy a reproducible Java 17 service with an unchanged local default port and an injected host port. | Build wrapper, artifact inspection and configuration test for 3000 and 10000. Java 17 runtime, Docker image, live bind and SIGTERM belong to CI or later approved smoke. |
| Operator can probe health only, without exposing state or user data. | MockMvc GET and HEAD pass, an untrusted Origin is denied, response is fixed. Confirm HTTP on actual Render host and verify no database or provider call is triggered by the health route. |
| Candidates and admins cannot reach unreleased features over the direct service. | Staging and production gate test denies jobs, registration, recovery, login, Google, admin writes and mail even with development flags. Review existing JWT/CSRF/cookie and mock delivery tests for regression. |
| Database operator controls migration independently and staging fails closed. | Offline tests reject missing credentials, insecure URL and mixed profiles, override Flyway/DDL to safe settings. Verify committed migration bytes, then validate staging identity, TLS, history, role and actual schema startup only with approval. |
| DevOps can review deployment changes before any cloud action. | Confirm one Free Docker service, the supported On Commit trigger in the staging Blueprint, health path, no provisioned database and only unsynced database settings. Verify local diff/path checks and run Actions after publication. |
| SRE can distinguish boot success from continuing database health and set capacity limits. | Health semantics and caps documented. Measure cold/warm timings, peak container RSS, throttling and shutdown on an approved disposable target. |
| Reviewer can reproduce and attribute evidence. | Offline commands, results, constraints, approvals and evidence links recorded in the [milestone](../codex-evidence/GJN-DEPLOY-BE-001.md). |

## Later approved acceptance commands

With the approved isolated database and verified credentials already available in the process, build the authorized commit with `docker build -t gjn-backend:stage-a .`. Using `--env DB_URL --env DB_USERNAME --env DB_PASSWORD` forwards configured variables without putting their values in the command. Use the approved database and keep the health host local for this first test.

```sh
docker run -d --name gjn-stage-a --memory=512m --cpus=0.1 \
  -p 127.0.0.1:10000:10000 -e PORT=10000 \
  --env DB_URL --env DB_USERNAME --env DB_PASSWORD gjn-backend:stage-a
curl -fsS http://127.0.0.1:10000/health
curl -fsSI http://127.0.0.1:10000/health
docker stats --no-stream gjn-stage-a
docker stop -t 30 gjn-stage-a
```

Wait for the startup event in `docker logs gjn-stage-a` before issuing the health checks. Expect a 200 on health GET/HEAD, 401 on anonymous application routes and no credentialed CORS headers on an untrusted origin. Verify POST and GET negative examples directly and use synthetic data. Test a missing DB env variable with networking disabled. Verify an unreachable disposable test DB and wrong schema cause startup failure under the approved test scope. Repeat required direct checks with the owner-approved assigned Render URL. Stage B/C browser, credential, actual provider and rate-limit/concurrency checks require incremental authorization.

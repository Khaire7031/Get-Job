# Backend Stage A operations

For the first production-backed smoke test, use the `production` profile and the independently verified production runtime credentials. The staging procedures below are historical. For production, use the deployment guide and the health and route-denial checks from the acceptance plan after separate approval. Keep fixture, failure-injection and recovery exercises isolated from production. [Production preparation](../codex-evidence/GJN-DEPLOY-BE-002-A.md)

Use the [deployment guide](render-deployment-guide.md), [environment inventory](backend-environment-variables.md) and [Neon procedure](neon-staging-and-migration-guide.md). After approval, record release SHA, image digest if available, expected staging target, sanitized health outcomes, cold/warm timings and peak memory. Use Render's assigned hostname and keep the first verification direct to the service.

| Symptom | Operator response |
| --- | --- |
| Initial or restarted instance | Check Deploy and Logs for the selected SHA, Spring start or early configuration failure, listener on Render PORT, Hibernate validation and the first passing health check. Use GET and HEAD. Confirm application, auth, admin and job paths are denied. |
| Cold request or gateway timeout | Check for Render sleep and Neon wakeup. Retry health with bounded backoff, record cold and warm times and check deploy events for a persistent failure. Avoid retrying future state-changing requests automatically. |
| Missing settings | Confirm staging is the sole selected profile and all three database variables exist. Check variable names and expected JDBC structure privately. Correct only approved values and manually deploy the same reviewed SHA. |
| Database unavailable or schema mismatch | Compare target mapping, roles, hostname, certificate status, schema history and Neon availability in owner-approved diagnostic channels. Resolve the target or migrations before retrying. Keep Flyway off in the service. |
| Failed migration | Stop the service rollout. Retain a sanitized error and preflight evidence. Review failed history, locks and actual object state with the migrator. Choose an approved forward repair or restore after validating a separate recovery branch. |
| OOM or crash loop | Inspect Render memory and exit events. Distinguish JVM OOM with process exit from container OOM kill. Capture peak RSS and workload counts without heap dumps containing user data. Reduce accepted concurrency if validated or move to a larger approved instance. |
| Gmail token error or suspected leak | Keep Gmail disabled or disable the affected approved live feature. Follow the owner rotation steps in the [security review](../security/backend-deployment-security-review.md). Validate solely in a separately approved test. |
| Future authentication service failure | Treat errors as a release gate. Check clock skew, issuer/audience, session DB state, rejected origin/CSRF, cookies and proxy path. Keep sensitive auth disabled until the cause and acceptance are verified. |
| Bad deployment | Select the last verified compatible artifact. Free rollback choices are limited to recent deploys. Verify schema compatibility and recheck health and restricted routes. Follow the Neon recovery procedure if schema rollback is required. |
| Future domain migration | Approve new hostname, TLS, redirects, origin and provider changes. Revalidate host-only cookies and expect sessions on the previous host to require sign-in again. Retest direct Render denials. |

`/health` serves a fixed body. It indicates the process can handle HTTP. Initial Spring startup depends on successful database connectivity and Hibernate schema validation. After startup the health route makes no database calls, so it cannot detect a later database outage. Use a separately approved read-only diagnostic for database readiness. Render's health response deadline is separate from general request and deployment timeouts. [Render health checks](https://render.com/docs/health-checks)

## Resource budget and measurement

| Component | Stage A starting point |
| --- | --- |
| Heap and GC | 64 MiB initial, 192 MiB max. Serial GC reduces JVM worker overhead on small CPU allocation. Two visible processors limit JVM ergonomic worker sizing and do not add CPU quota. Exit on JVM OOM lets the platform observe and recover from a failure. |
| Native, metaspace, code and stack | Initial planning allowance about 100–200 MiB for non-heap JVM/JNI/native memory, including metaspace, JIT/code cache, direct buffers, stacks and libraries. Java thread stacks target 512 KiB each, subject to JVM behavior. Treat the allowance as an estimate. |
| Web and DB | Up to 16 Tomcat workers, 64 connections, backlog 16. Hikari max 4 and min idle 0. Reserve capacity for startup metadata reads, concurrent connection establishment and temporary deployment overlap. |
| Argon2id and PDF | Current Argon2id uses 19,456 KiB per operation. Four concurrent hashes use about 76 MiB before other allocations. Keep the existing parameters. Stage B needs measured bounded hash concurrency and CPU/latency checks. PDF validation and MIME encoding allocate beyond the 5 MiB file cap. Multipart disk spooling can still be followed by in-memory parsing. Test realistic encrypted/truncated/large PDFs and cap concurrent parsing before enabling. |
| Flyway | Owner-side execution moves migration CPU and heap outside Render. Observe Neon locks, query duration, growth and timeout on each approved migration. |

These are starter estimates for idle and health-only traffic. Leave headroom for bursts, cgroup overhead and temporary allocations. Start with a disposable Docker and PostgreSQL setup using the approved staging procedure. Capture image digest and bytes with `docker image inspect`, JVM startup and first healthy timing, and cgroup/RSS under `docker stats` at `--memory=512m --cpus=0.1`. Compare host versus Render cold and warm samples, including Neon wakeup. Validate SIGTERM after HTTP readiness. Keep raw diagnostics local. Sustained RSS above roughly 80% of the cap, repeated CPU throttling, health/proxy deadline misses, low heap headroom or unacceptable latency under the approved workload should trigger retuning or a larger instance before opening traffic. No live peak, startup-to-health or image size measurement exists for this milestone.

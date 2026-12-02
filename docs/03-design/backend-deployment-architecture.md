# Backend deployment architecture

## Owner-approved database target

GJN-DEPLOY-BE-002-A changes the first Render smoke-test target to the existing Neon production branch. This avoids managing another branch on the Free plan. The first service must explicitly use the Spring `production` profile and a separately verified restricted runtime role. The original dedicated staging design below remains reference material for a future environment. The staging profile remains available and its defaults in the Blueprint and image must be overridden explicitly for the approved production-backed service. The existing development and disposable integration targets remain isolated.

Direct use of production removes the staging buffer for schema and role changes. Complete authenticated target verification and read-only inspection before proposing mutations. Keep production health-only, leave startup Flyway disabled, and require owner approval of exact migrations, grants and recovery before applying any changes. [Production preparation](../codex-evidence/GJN-DEPLOY-BE-002-A.md)

Stage A uses HTTPS → Render Docker → dedicated Neon staging PostgreSQL. Render terminates TLS and forwards HTTP to Tomcat. Staging ignores forwarded headers, supports GET/HEAD `/health` and denies other routes at the Spring Security boundary, including requests sent directly to Render. Production keeps its existing health-only policy. Development retains its own routes and local Flyway behavior. Maven targets Java 17.

| Stage | Scope and release condition |
| --- | --- |
| A | Owner-approved infrastructure smoke test. Start on Render using migration-validated synthetic staging data and a read-only runtime role. Health is the only public route. |
| B | Separately approve a restricted audience and backend capability changes for registration, OTP, login, refresh, logout and recovery. Require persistent rate limits, tested proxy identity, environment-specific keys, Gmail gate clearance and dedicated acceptance for Google. |
| C | GJN-INT-002 implements the Vercel proxy and validates browser and mobile behavior, including redirects, cookies, CSRF and errors. |
| D | Separate public release decision after [production gates](../security/authentication-production-readiness.md), GJN-JOB-005 seven-day discovery enforcement, privacy/legal review and application email abuse/replay controls. Candidate profiles and resume management follow their own product scope. |

## Future same-origin Vercel proxy

Prefer external rewrites from the exact origin `https://get-job-now-frontend.vercel.app` to the approved backend host for explicit API paths. This avoids cross-site refresh cookies for the browser. Validate the proxy on the deployed Preview/acceptance setup before wiring live auth, and keep production origin configuration pinned to the exact URL. [Vercel rewrites](https://vercel.com/docs/routing/rewrites)

| Boundary | GJN-INT-002 acceptance |
| --- | --- |
| Credentials | Forward Cookie, Authorization and X-CSRF-TOKEN. Preserve every Set-Cookie header and host-only attributes. Confirm the browser stores it under the frontend host. Keep refresh/CSRF cookies Secure, HttpOnly and SameSite=Strict with Path=/ and no Domain. Keep access tokens in frontend memory. Verify login, refresh rotation and logout across reloads and tabs. |
| Origin, HTTPS and client identity | Verify the exact browser Origin against explicit policy, including the Google flow's secure same-origin check. Measure what Host, Origin and forwarding headers arrive. Existing CORS has an empty allowlist and no credentialed cross-origin access. Existing limits use the servlet remote address. Before enabling auth, establish a trusted ingress boundary that discards untrusted forwarding input and derives client identity from validated proxy metadata. Test direct Render access, untrusted origins and spoofed headers as well as shared-IP behavior. A rewrite alone grants no access. |
| Response cache | Preserve `Cache-Control: no-store` on authentication and sensitive errors. Disable external-rewrite caching for these routes and confirm both authenticated and anonymous responses stay out of the CDN cache. |
| Uploads | Verify raw multipart boundaries and streamed request behavior. Existing file/request caps are 5/6 MiB. A proxy implemented as a Function has a different payload budget. Check limits at each hop, preserve 413 and test realistic PDF sizes before exposing uploads. Stage A stores no resumes. |
| Timeouts | External rewrites have a documented 120-second limit. A cold request can see a loading page, proxy 502 or an interruption. Measure cold and warm paths, implement bounded health retries and require operation-specific retry rules for registration, OTP and application POSTs. [Vercel limits](https://vercel.com/docs/limits) |

Render Free gives the owner a Git-to-container path with HTTPS and a basic health check while retaining Neon. A paid always-on service removes free-tier sleep and gives more CPU or RAM for authenticated traffic. Self-managed virtual machines add patching, TLS and operating overhead. A function-based runtime requires separate evaluation of JVM cold start, database pool lifetime and upload limits. The initial choice validates infrastructure only. [Render Free](https://render.com/docs/free)

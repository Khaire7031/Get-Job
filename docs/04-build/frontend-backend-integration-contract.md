# Frontend and backend integration contract

Production defaults to health-only. The optional candidate beta uses the trusted same-origin HTTPS proxy. Production authentication POSTs require exactly one browser `Origin` equal to `GJN_AUTH_PRODUCTION_BROWSER_ORIGIN`. The backend checks this value without using forwarded scheme, host, port, or IP headers. The proxy must preserve the browser Origin and must not synthesize it for missing or untrusted requests. It must also preserve the existing CSRF bootstrap, Authorization, Cookie, every individual Set-Cookie header, status, body and Cache-Control. Cross-origin preflight remains denied. Application authorization works independently of Vercel Deployment Protection. See the [readiness gates](../security/authentication-production-readiness.md).

The route tables describe the development contract unless they specify production behavior. The production candidate beta admits scoped candidate authentication and keeps business APIs and privileged authentication disabled. Resume storage and management have no API in this release.

## Routing and trust

| Environment | Browser-facing origin | Upstream |
| --- | --- | --- |
| Local | HTTPS on localhost:5173 with an approved local certificate for browser auth tests | Spring Boot on loopback port 3000 through Vite |
| Hosted | `https://get-job-now-frontend.vercel.app` | `https://get-job-gm3j.onrender.com` over verified HTTPS |
| Future domain | Explicitly approved HTTPS frontend origin | Deployment-configured backend destination |

Use relative paths. Preserve `/health`, `/api/auth/**`, `/api/candidates/me/profile`, `/api/job-posts` and descendants, `/api/admin/job-posts` and descendants, and `/email/send` exactly when forwarded. Place these routes before the SPA fallback. In a health-only hosted smoke test, expose only the approved GET/HEAD health path through the frontend proxy. Configure development proxy targets per environment. The HTTP loopback hop does not itself make the backend perceive HTTPS. A health-only local check may use HTTP, while browser authentication acceptance needs HTTPS and verified browser cookie behavior.

The backend allows zero cross-origin browser origins and disables credentialed CORS. The trusted *browser* origin is the single configured frontend origin for the environment. There is no backend CORS allowlist entry required for truly same-origin browser traffic. Do not reflect Origin, automatically trust preview domains, strip Origin to suppress checks, or add credentialed wildcard CORS. Google additionally requires an explicit Origin, `request.isSecure()`, and matching effective scheme, host and port. If the proxy preserves the browser Origin while the API sees only the upstream hostname or HTTP scheme, Spring can reject legitimate requests. Rewriting Host for upstream routing does not solve browser origin validation.

At the trusted ingress, strip client-supplied forwarding headers and reconstruct only the metadata the ingress can authenticate. The backend must only honor effective scheme and host from a verified proxy boundary. Staging explicitly disables forwarded-header handling. The reviewed production source does not define a trusted-proxy chain. Auth throttling reads the servlet remote address, so a proxy can pool users under a single address. Blindly enabling forwarded headers can let clients evade limits or change perceived origin if the upstream is directly reachable. For any future auth release, first demonstrate actual Host, scheme, Origin and client IP handling. If the deployed rewrite cannot supply trustworthy metadata, propose a separately approved, narrowly scoped ingress/backend trust configuration. Simply enabling wider CORS does not fix the trust boundary.

| Verify through Vite and, under separate approval, in the deployed browser | Required behavior |
| --- | --- |
| Request forwarding | Preserve method, query, body, original Origin, Authorization, Content-Type including multipart boundary, Cookie, X-CSRF-TOKEN and If-Match |
| Response forwarding | Preserve status, media type, ETag, Retry-After, WWW-Authenticate and each Set-Cookie as its own header, including expirations |
| Cookies and redirects | Browser stores host-only cookies on the frontend host. Preserve paths and attributes. No auth redirect to the Render host, no HTTPS downgrade, and no assumption that provider redirects preserve unsafe request bodies. |
| Caching | Disable shared caching for auth, admin, email and responses carrying user data or cookies. Preserve no-store. Verify rewritten responses cannot be replayed to another user. |
| Limits and failure handling | Verify multipart and JSON sizes, transport timeouts and provider error forwarding. Preserve application problem bodies. Handle non-JSON edge errors even on API URLs. |
| Ingress trust | Approved frontend origin succeeds in the isolated auth environment. Direct untrusted origins and spoofed forwarding values gain no permissions. Confirm client IP handling under shared and distinct addresses. |

Vercel supports external rewrites. Its proxy limit is 120 seconds and rewrite caching behavior depends on configuration. These capabilities do not establish compatible request metadata, cookie handling or applicable upload limits for this project. [Vercel rewrites](https://vercel.com/docs/routing/rewrites) · [Vercel limits](https://vercel.com/docs/limits)

## Endpoint matrix

All paths are exact as shown. **JSON** means `application/json`, with fields required unless marked optional. Auth routes returning JSON use `{message}` for a notice, `{nonce}` for a Google attempt, `{headerName, token}` for CSRF, and `{accessToken, tokenType, expiresIn, user}` for a grant. `tokenType` is `Bearer`, `expiresIn` is seconds, and `user` is `{id, fullName, email, role, emailVerified}`, with UUID id and boolean emailVerified. Values in the other auth response fields are strings.

| Role | Dashboard destination | Access |
| --- | --- | --- |
| `CANDIDATE` | `/dashboard` | Public jobs where enabled, own candidate profile and eligible application submission. Public password and Google signup create candidates only. |
| `HR` | `/hr/dashboard` (future) | Public jobs where enabled. HR sign-in and private recruitment APIs are disabled pending verified identity and approved onboarding. |
| `ADMIN` | `/admin` | Development job management and publication. Candidate-private routes require the candidate role. Production access awaits GJN-ADMIN-002. |

Use the authoritative `user.role` returned by login, refresh, Google sign-in or `GET /api/auth/me` for dashboard routing. Dashboard paths are frontend destinations. Existing grants continue to emit `CANDIDATE` or `ADMIN` according to environment. Pending, disabled and unverified accounts cannot establish or use sessions. Recognized protected routes return `401` for missing, invalid or inactive credentials and `403` for valid authentication with insufficient permission. Disabled or unknown routes are denied by default and can return `401` when the route gate does not resolve a bearer. Trusted role changes revoke existing sessions and require fresh sign-in.

| Method and path | Request | Access and proof | Success | Route-specific failures |
| --- | --- | --- | --- | --- |
| GET /health | No body | Anonymous, including production | 200, `text/plain;charset=UTF-8`, `Welcome to GetJobNow Application!` | Untrusted Origin can return 403 |
| HEAD /health | No body | Same as GET | 200 with no body | Same origin handling as GET |
| POST /api/auth/register | JSON fullName, email, password | Development registration, no CSRF header | 202 notice, registration cookie | 400 registration input, 429 IP, 503 registration unavailable |
| POST /api/auth/resend-otp | JSON email | Registration cookie for actual resend, no CSRF header | Generic 202 notice | 400 malformed input, 429 IP, 503 registration unavailable |
| POST /api/auth/verify-email | JSON email, otp | Registration cookie, no CSRF header | 204, clears registration cookie | 400 invalid proof or input, 429 IP, 503 registration unavailable |
| GET /api/auth/csrf | No body | Development JWT chain, anonymous | 200 CSRF JSON and cookie as needed | Gate denial when disabled |
| POST /api/auth/login | JSON email, password | CSRF pair, no bearer | 200 grant, sets refresh and clears CSRF cookie | 401 invalid credentials, 429 IP, 503 auth unavailable |
| POST /api/auth/refresh | No body | CSRF pair and refresh cookie | 200 grant, rotates refresh cookie | 401 invalid/replayed/missing refresh, clears refresh cookie. Also 429 IP or 503. |
| POST /api/auth/logout | No body | CSRF pair, refresh cookie when present | 204, clears refresh and CSRF cookies | 503 auth unavailable |
| GET /api/auth/me | No body | Current candidate or admin bearer, no CSRF header | 200 user | 401 invalid or inactive bearer |
| POST /api/auth/google/attempt | No body | Google enabled, CSRF pair, same-origin HTTPS Origin | 200 nonce, login-attempt cookie | 403 origin/CSRF, 429 IP, 503 auth unavailable |
| POST /api/auth/google | JSON credential, optional code | Google enabled, CSRF pair, HTTPS Origin, login-attempt cookie | 200 grant and refresh cookie, clears attempt and CSRF cookies. 202 JSON `{code:"mailbox_verification_required"}` for mailbox proof. | 401 invalid credentials or proof, 403 origin/CSRF, 429 IP, 503 auth unavailable |
| POST /api/auth/google/link/attempt | No body | Current bearer, CSRF pair, HTTPS Origin | 200 nonce, link-attempt cookie | 401 invalid bearer, 403 origin/CSRF, 429 IP, 503 auth unavailable |
| POST /api/auth/google/link | JSON credential, password, optional code | Current bearer, CSRF pair, HTTPS Origin, link-attempt cookie | 204 clears link cookie, or 202 mailbox proof as above | 401 invalid bearer/credentials/proof, 403 origin/CSRF, 429 IP, 503 auth unavailable |
| POST /api/auth/forgot-password | JSON email | CSRF pair, may reuse browser binding | Generic 202 notice, recovery browser cookie when issued | 400 input, 503 auth unavailable |
| POST /api/auth/resend-reset-otp | JSON email | CSRF pair and recovery browser cookie for actual resend | Generic 202 notice | 400 input, 503 auth unavailable |
| POST /api/auth/verify-reset-otp | JSON email, otp | CSRF pair and recovery browser cookie | 200 notice, reset authorization cookie | 400 OTP format, 401 invalid proof, 503 auth unavailable |
| POST /api/auth/reset-password | JSON newPassword | CSRF pair and both recovery cookies | 200 notice, clears recovery cookies and revokes sessions | 400 password input/reuse, 401 invalid proof, 503 auth unavailable |
| GET or HEAD /api/job-posts | Optional zero-based page and size query parameters | Public development | 200 PublicJob array on GET and X-Total-Count | 400 invalid pagination, profile gate when disabled |
| GET or HEAD /api/job-posts/{id} | UUID path | Public development | 200 PublicJob detail on GET | 404 missing or hidden, 400 malformed UUID |
| POST /api/job-posts | JSON JobWrite plus optional status DRAFT | Admin bearer | 201 AdminJob and ETag | 400 input, 409 duplicate, 422 publication rules |
| GET or HEAD /api/admin/job-posts | No body | Admin bearer | 200 AdminJob array on GET | Security gate |
| GET or HEAD /api/admin/job-posts/{id} | UUID path | Admin bearer | 200, AdminJob on GET, ETag | 400 invalid UUID, 404 missing |
| PUT /api/admin/job-posts/{id} | JSON JobWrite and If-Match | Admin bearer | 200 AdminJob and ETag | 400, 404, 409, 412, 422, 428 as applicable |
| PATCH /api/admin/job-posts/{id}/status | JSON status and If-Match | Admin bearer | 200 AdminJob and ETag | 400, 404, 409, 412, 422, 428 as applicable |
| DELETE /api/admin/job-posts/{id} | If-Match, no body | Admin bearer | 204 and ETag | 400, 404, 409, 412, 428 as applicable |
| POST /api/admin/job-posts/import/preview | JSON ImportRequest | Admin bearer | 200 ImportResponse, advisory only | 400 envelope/count, 413 bytes, 415 media type, 500 unexpected |
| POST /api/admin/job-posts/import | JSON ImportRequest | Admin bearer | 200 ImportResponse, may have partial success | Same request-level errors. 500 may follow earlier commits. |
| PUT /api/admin/job-posts/{id}/public-content | JSON ReviewedContent and If-Match | Admin bearer | 200 AdminJob and ETag | 400, 404, 409, 412, 422, 428 as applicable |
| POST /email/send | Multipart, exactly one JSON application and one PDF resume | Candidate bearer, signed-in email must match | 200 text/plain `Application email sent successfully!` | 400 input, 404 job, 413 size, 415 format/media, 422 job details, 502 unconfirmed delivery, 503 unavailable |

HEAD reads have no response body. All admin job and application routes use bearer authorization and are exempt from the CSRF token check. Protected routes can additionally return security 401 or 403. JSON parsing or content negotiation may reject a request before controller validation. Production security blocks business routes before normal route handling. GJN-DEPLOY-BE-002-C records prior sampled live acceptance.

### Candidate profile (GJN-PROFILE-002)

| Method and path | Body | Success |
| --- | --- | --- |
| GET `/api/candidates/me/profile` | None | `200` with profile JSON and its `ETag`. Before the first save, metadata is null, editable scalars are null, arrays are empty and the ETag is `"profile-empty"`. Reading does not create a row. |
| PUT `/api/candidates/me/profile` | Editable fields as a JSON object, with `If-Match` set to the last returned ETag | `200` with the saved JSON and a new `ETag`. Use the quoted empty tag for the first save. |

Both routes require a development JWT session for an active, verified candidate. Send `Authorization: Bearer <accessToken>` through the same-origin proxy. PUT also requires `Content-Type: application/json`. These bearer routes use no CSRF token or refresh cookie. Forward `If-Match` and preserve `ETag` and `Cache-Control: no-store`. Keep profile state private to the signed-in candidate.

Example PUT body:

```json
{
  "phone": "+91 55512 34567",
  "currentLocation": "Pune",
  "experienceLevel": "FRESHER",
  "totalExperienceMonths": 0,
  "skills": ["Java", "SQL"],
  "github": "https://github.com/example"
}
```

Example response with `ETag: "profile-756857d0-6785-4bbd-9da8-d3eb5cbdfcf6-0"`:

```json
{
  "profileId": "756857d0-6785-4bbd-9da8-d3eb5cbdfcf6",
  "userId": "71fafd0c-f587-425e-90d2-bca01b12180b",
  "fullName": "Example Candidate",
  "email": "candidate@example.invalid",
  "profile": {
    "phone": "+915551234567",
    "currentLocation": "Pune",
    "highestQualification": null,
    "degree": null,
    "institution": null,
    "graduationYear": null,
    "experienceLevel": "FRESHER",
    "totalExperienceMonths": 0,
    "currentCompany": null,
    "currentDesignation": null,
    "skills": ["Java", "SQL"],
    "experienceSummary": null,
    "certifications": [],
    "linkedin": null,
    "github": "https://github.com/example",
    "portfolio": null,
    "leetcode": null,
    "hackerrank": null,
    "geeksforgeeks": null
  },
  "createdAt": "2026-12-03T10:00:00Z",
  "updatedAt": "2026-12-03T10:00:00Z",
  "version": 0,
  "completionPercentage": 70,
  "missingRequiredFields": ["resume"],
  "profileReady": true,
  "resumeAvailable": false,
  "applicationReady": false
}
```

All editable fields are optional. PUT replaces them in full. Omit a field or send null to clear it. Blank scalar strings become null. For `skills` and `certifications`, omitted, null and empty values all produce empty arrays. Strings are trimmed. List entries must be nonblank and are deduplicated case-insensitively, retaining the first spelling and position. Render profile text as plain text. The profile ID and user ID are UUID strings. Account name and verified email come from the current account. Timestamps are ISO 8601 strings. Version starts at zero and increases on each successful save. Treat the ETag as opaque.

| Editable fields | Type and limits |
| --- | --- |
| `phone` | String, up to 32 characters before normalization. Starts with `+` and accepts spaces, parentheses, periods and dashes as separators. Stored as `+` and 7–15 digits starting with a nonzero digit. |
| `currentLocation`, `degree`, `currentCompany`, `currentDesignation` | String, up to 150 characters each |
| `highestQualification`, `institution`, `experienceSummary` | String, up to 100, 200 and 500 characters respectively |
| `graduationYear` | Integer from 1900 to the current UTC year plus 10 |
| `experienceLevel`, `totalExperienceMonths` | `FRESHER` or `EXPERIENCED` and an integer from 0 to 720. When both are supplied, freshers use zero and experienced candidates use a positive value. Employer fields are optional for both. |
| `skills`, `certifications` | String arrays with at most 30 and 10 entries, with 60 and 150 characters per entry respectively. Limits apply before deduplication. |
| `linkedin`, `github`, `leetcode`, `hackerrank`, `geeksforgeeks` | HTTPS URL strings, up to 2,048 characters, on `linkedin.com`, `github.com`, `leetcode.com`, `hackerrank.com`, and `geeksforgeeks.org` respectively or their subdomains. Use the default HTTPS port. |
| `portfolio` | HTTPS URL string, up to 2,048 characters, with a valid host and optional port |

Text limits count UTF-16 code units after trimming. Control characters and URLs with embedded credentials are rejected. URLs are stored for reuse without fetching them. The request is limited to 128 KiB.

Completion adds 10 percentage points for each of the following: valid account name, verified account email, phone, location, qualification or degree, institution or graduation year, experience level or months, any skill, experience summary or any certification, and any professional link. Employment fields do not affect completion. The score measures profile detail only. `missingRequiredFields` lists any missing `fullName`, `email`, and `phone`, then `resume`. `profileReady` means the name, verified email and phone are available. Both `resumeAvailable` and `applicationReady` are false until resume management is implemented.

Errors use `application/problem+json` with a `code`. A `400 invalid_fields` response includes `errors`, for example `[{"field":"skills[0]","message":"Supply a nonblank text item."}]`. Other errors include `400 invalid_request` for malformed JSON, duplicate keys or unsupported fields such as `userId`, `400 invalid_profile_version` for weak, wildcard, malformed or multiple validators, `401 authentication_required` for missing or inactive authentication, `403 forbidden` for disallowed access, `413 profile_too_large`, `415 unsupported_media_type`, and `428 profile_version_required` when `If-Match` is absent. On `412 profile_version_stale`, reload and reconcile local edits before resubmitting. Concurrent first saves can produce one `200` and one `412`.

### Fields and validation

- Auth emails are validated and normalized. Send strings only and retain leading zeros in six-digit OTP and Google mailbox code. Registration full name is nonblank and at most 120 characters. Registration and reset passwords use a default minimum of 12, maximum 128 Unicode code points and 512 UTF-8 bytes, with control characters rejected. The Google credential is the ID token from Google Identity Services, bound to the fresh backend nonce and the matching attempt cookie. Account linking also proves the current password. Use the current attempt when submitting mailbox proof.
- **JobWrite** requires companyName and jobTitle. Optional single-line strings (up to 240) are sourcePlatform, postedByName, postedByDesignation, postedDateText, visibility, location, workMode, employmentType, experience, salary, domain, project, hrName, hrFirstName, hrLastName, hrDesignation and applicationDeadline. Optional long text (up to 30,000) is originalPostText, jobDescription and applicationInstructions. Optional validated URLs (up to 2,048) are postUrl, postImageUrl, postedByLinkedin, postedByImageUrl, companyLinkedinUrl, companyWebsite, hrLinkedinUrl and applicationUrl. Optional bare mailboxes are hrEmail and applicationEmail. Optional keySkills and hashtags are arrays of up to 100 nonblank strings of up to 120 characters each. Optional additionalContacts is an array of up to 25 objects with optional name, designation, linkedinUrl, email and contactType. PUT replaces optional values and preserves status. PATCH accepts DRAFT, ACTIVE, CLOSED, EXPIRED or ARCHIVED subject to lifecycle validation. Publication checks the optional deadline as an ISO calendar date. Send a single quoted numeric ETag in If-Match and reload on 412.
- **AdminJob** contains the JobWrite field names, id, status, createdAt, updatedAt and optional ReviewedContent fields. keySkills, hashtags and additionalContacts are historical JSON-text strings in admin responses. createdAt and updatedAt are local date-time values without a zone. Admin responses also include publishedAt, publicVisibleAt, earlyAccess and publiclyDiscoverable. Restrict raw source and recruiter information to admin views. **PublicJob** contains only id, jobTitle, companyName, companyLinkedinUrl, location, workMode, employmentType, experience, salary, domain, keySkills as a string array, postUrl, applicationDeadline, status, createdAt, updatedAt, publishedAt, publicVisibleAt, earlyAccess, applicationAvailable, emailApplicationAvailable and indexingEligible. Detail also includes approved ReviewedContent. Suppressed scalar values can be null, and absent reviewed fields are omitted. Render content as plain text.
- **ReviewedContent** requires publicJobDescription and publicApplicationInstructions (4,000 and 2,000 characters). publicApplicationUrl and publicCompanyUrl are optional validated HTTPS URLs up to 2,048 characters. Review applies additional content and link restrictions. See the [job API guide](job-management-api-guide.md) and [ingestion guide](job-ingestion-api-guide.md).
- **ImportRequest** is `{jobs:[...]}` with 1–100 rows by default and a 2 MiB raw request cap. Each row uses JobWrite and may omit status or specify DRAFT. **ImportResponse** is `{summary:{total,ready,created,invalid,duplicate,conflict,failed},results:[{rowNumber,outcome,errors?,jobId?,status?}]}`. Outcomes are READY, CREATED, INVALID, DUPLICATE_EXISTING, DUPLICATE_IN_BATCH, CONFLICT and FAILED. Errors are `{field,code}`. Results are ordered and one-based. Inspect each row even on HTTP 200. Preview reserves nothing. Null source URLs can duplicate on retry.
- **Application** requires jobId UUID, candidateName up to 120, candidateEmail up to 254, phone up to 32 and boolean replySharingConsent set to true. The backend replaces name and email with account values after checking the email. Optional fields are education and institution up to 150 each, experienceSummary up to 500, skills up to 12 items of at most 60, certifications up to five items of at most 150, and linkedin, github, leetcode, hackerrank and geeksforgeeks URLs up to 2,048. Attach a readable unencrypted PDF (5 MiB file, 6 MiB multipart request limit). Let the browser choose the multipart boundary. Avoid storing or logging form data and resumes.

### Job publication and discovery (GJN-ADMIN-001 and GJN-JOB-UI-001)

Create via `POST /api/job-posts` and edit via `PUT /api/admin/job-posts/{id}` using JobWrite. For example:

```json
{"jobTitle":"Platform Engineer","companyName":"Example Labs","location":"Pune","keySkills":["Java"],"hrEmail":"recruiter@example.invalid"}
```

Creation returns `201`, `ETag: "0"` and an AdminJob containing `"status":"DRAFT","publishedAt":null,"publicVisibleAt":null`. Save each returned ETag verbatim. Send it in `If-Match` for edits, review, status changes and archive. Review with `PUT /api/admin/job-posts/{id}/public-content`:

```json
{"publicJobDescription":"Build Spring services.","publicApplicationInstructions":"Submit a PDF resume."}
```

Publish with `PATCH /api/admin/job-posts/{id}/status`, using the review response ETag and body `{"status":"ACTIVE"}`. First publication returns UTC instants. For example, the AdminJob metadata is `"publishedAt":"2026-12-03T08:00:00Z","publicVisibleAt":"2026-12-06T08:00:00Z","earlyAccess":true,"publiclyDiscoverable":false`. The deadline is inclusive through the specified UTC date. A valid `hrEmail` or reviewed external application URL is required. Replacement clears the review and hides public reads until reapproval. A repeat publish or reopening retains the original period. Legacy rows with both timestamps null require review and an explicit publish, even when their stored status is ACTIVE. ARCHIVED is terminal.

The same-origin frontend constructs `/job/{id}` with its configured public origin. Anonymous `GET /api/job-posts/{id}` returns immediate reviewed detail after publication. A sample response is:

```json
{
  "id":"59c2a663-6944-4ebf-aa70-10f18f281025",
  "jobTitle":"Platform Engineer","companyName":"Example Labs","companyLinkedinUrl":null,
  "location":"Pune","workMode":null,"employmentType":null,"experience":null,"salary":null,
  "domain":null,"keySkills":["Java"],"postUrl":null,"applicationDeadline":null,
  "status":"ACTIVE","createdAt":"2026-12-03T07:50:00","updatedAt":"2026-12-03T08:00:00",
  "publishedAt":"2026-12-03T08:00:00Z","publicVisibleAt":"2026-12-06T08:00:00Z",
  "earlyAccess":true,"applicationAvailable":true,"emailApplicationAvailable":true,"indexingEligible":false,
  "publicJobDescription":"Build Spring services.","publicApplicationInstructions":"Submit a PDF resume."
}
```

Use `earlyAccess` for the badge and `applicationAvailable` for the Apply state. Enable the authenticated PDF email flow only when `emailApplicationAvailable` is true. Reviewed closed or expired jobs with publication metadata can return details with applications disabled. Draft, archived, unpublished and review-invalidated jobs return `404 job_not_found`. Invalid UUIDs return 400. Handle `409 invalid_job_transition` or `duplicate_job`, `422 job_not_publishable` or `unsafe_public_content`, `428 job_version_required` and `412 stale_job`. Reload on stale writes.

`GET /api/job-posts?page=0&size=50` keeps the existing JSON array and returns `X-Total-Count` across eligible rows. Defaults are page 0 and size 50, with size 1–100. Sort order is visibility timestamp descending then UUID ascending. Request subsequent pages until the total is covered. Summaries omit reviewed detail fields. No dedicated backend search, homepage, latest or related-job route exists. Future public discovery and its totals must reuse the same database predicate.

The public API returns `Cache-Control: no-store`, and detail includes `X-Robots-Tag: noindex, nofollow` when indexingEligible is false. Set matching metadata or response headers on the actual frontend HTML route, and exclude ineligible URLs from sitemaps and public discovery links. Direct UUID links are shareable. Robots directives do not restrict access.

## Session and rate limits

Store access JWTs and the CSRF bootstrap value in memory. Use browser-managed same-origin cookies and send the bootstrap token as `X-CSRF-TOKEN` where required. JWT access defaults to 15 minutes. Refresh rotates an opaque cookie with a seven-day absolute lifetime and a 24-hour inactivity deadline. Reuse can revoke the session family. Current-user and role checks are server-side. Password reset revokes existing sessions.

| Cookie | Browser path | Lifecycle |
| --- | --- | --- |
| `__Host-gjn-registration` | / | 30 minutes by default, clears on verification |
| `__Host-gjn-csrf` | / | Browser session, refreshed through bootstrap after auth clears it |
| `__Host-gjn-refresh` | / | Remaining idle/absolute lifetime, rotated by refresh and cleared on rejection or logout |
| `__Host-gjn-google-login`, `__Host-gjn-google-link` | / | Five-minute attempt, reissued for mailbox proof and cleared on success |
| `__Host-gjn-reset-browser` | / | One-hour browser binding, cleared after reset |
| `__Secure-gjn-reset-authorization` | /api/auth/reset-password | Five-minute single-use grant, cleared after reset |

All are host-only, Secure, HttpOnly and SameSite=Strict. Preserve the reset cookie's browser-visible path. On application load, bootstrap CSRF and attempt one coordinated refresh where auth is enabled. Reboot CSRF after login or logout before the next protected POST. Queue concurrent calls behind a single refresh per tab and use an exclusive same-origin lock across tabs for refresh and logout. Broadcast state changes without credentials. If coordination is unavailable, use one refresh-owning tab or require sign-in. On protected read 401, recover once and retry the read once. On expired/rejected refresh, clear in-memory state and offer sign-in. On 403, distinguish missing proof from lack of permission. Clear local state on logout and surface an unconfirmed server-side logout. Preserve a validated app-relative job details route for return after sign-in. Reject external and protocol-relative redirect targets.

Auth defaults are 60 requests per IP per hour and 20 per email/action per hour where enforced, with a five-request Google mailbox ceiling. OTP defaults are five attempts, 60 seconds before resend, five deliveries per hour, five-minute registration validity and ten-minute reset validity. Apply a visible cooldown and respect `Retry-After` when supplied. Registration and recovery may suppress information via generic success or proof errors. Logout and reads do not inherit a global quota from this design. No route-specific job/application retry protection is established.

## Errors

Spring MVC and security commonly return `application/problem+json` with `status` and `code`, plus `type`, `title`, optional `detail` and framework-dependent `instance`. Validation may include `errors:[{field,message}]`. The security response is smaller. The CORS denial can be plain text. Provider 4xx/5xx, timeouts and proxy error pages can use a different format. Branch on media type and status before parsing. Never log secrets, identity payloads, recruiter details or raw upstream bodies.

| Status | Codes or handling |
| --- | --- |
| 400 | `invalid_request`, `invalid_fields`, `unsupported_registration_field`, `invalid_registration_input`, `invalid_email`, `invalid_password`, `invalid_verification`, `invalid_otp_format`, `invalid_otp`, `password_reused`, `invalid_job_version`, `invalid_job_contact`, `invalid_import_request`, `invalid_batch_size`, `invalid_parts`, `candidate_email_mismatch`, `consent_required`, `invalid_candidate`, `invalid_profile_url`, `empty_resume`, `invalid_pdf` as applicable |
| 401 | `authentication_required`, `invalid_credentials`, `invalid_reset_proof`. Refresh rejection means stop automatic recovery. |
| 403 | `forbidden`, `csrf_invalid`, or plain CORS denial. Rebootstrap only for a confirmed CSRF issue and replay only when safe. |
| 404 / 405 | `job_not_found` for missing/hidden records. MVC may report `request_failed` for routing errors when they reach MVC. Security can deny first. |
| 409 / 412 | `duplicate_job`, `invalid_job_transition`, `stale_job`. For stale versions reload and reconcile. |
| 413 / 415 | `upload_too_large`, `import_too_large`, `unsupported_media_type`, `unsupported_resume`. Fix the payload. |
| 422 / 428 | `job_not_publishable`, `unsafe_public_content`, `invalid_job_details`, `invalid_recruiter_email`, `job_version_required` |
| 429 | `rate_limited`. Check `Retry-After`, when present. |
| 500 / 502 / 503 | `internal_error`, `email_upstream_failure`, `authentication_unavailable`, `registration_unavailable`, `email_unavailable`. Preserve a safe fallback for platform failures. |

## Timeouts, retry and acceptance

Render Free can spin down after 15 minutes. Earlier owner-observed startup was 95.893 s and public warm health was 358–360 ms. Neither measures a proxied cold browser request. Hikari defaults are four connections, zero minimum idle, 30 s acquisition and 15 s driver connection. Docker configures 64–192 MiB heap, Serial GC and exit on JVM OOM. The repository sets a 15 s graceful shutdown phase explicitly for staging. Production shutdown behavior and a universal synchronous API deadline were not established. The earlier isolated 100-row import trials took 56.659–56.976 s at the service boundary, before any proxy overhead. [Render Free](https://render.com/docs/free) · [Import benchmark evidence](../codex-evidence/GJN-JOB-002.md)

Start with an interactive pending indication after a few seconds. For routine reads, use an approximately 10–15 s warm-response deadline. Allow a user-initiated cold health check a longer bounded window below the hosted proxy cap. Give an explicitly started bulk import a separate budget based on isolated and then approved end-to-end measurements. An aborted or timed-out client request can still complete server-side. Use at most one bounded backoff retry for transient safe GET/HEAD failures within the overall deadline. Honor Retry-After. Never automatically retry account creation, mail or OTP sends, application submissions, password changes, Google proof or ambiguous refresh, or blindly replay writes. Refresh admin state before reconciling a lost import or job-edit response.

For GJN-INT-002-B, configure the relative path mappings and one centralized HTTP client in the frontend. Start with loopback GET and HEAD health, exact body and media type, path preservation, API errors and no SPA fallback. In a separately approved isolated auth setup, verify the table of proxy properties, cookie storage and clearing, path-scoped reset, role checks, expired tokens and multi-tab refresh. Use fake provider and candidate fixtures. Cloud browser, forwarding trust, cookie integration and provider activation require separate acceptance. The earlier deployment's effective SHA, profile and Auto-Deploy status remain outstanding. No keep-alive or database readiness query is part of the health integration.

At review time, the sibling frontend contained pending Vite health routing and a Vercel rewrite into a health-only function. The function deliberately controls its own timeout and translates upstream failures. Compare those health-specific behaviors with the direct health contract during frontend acceptance. Do not extend that function to business routes without reviewing header preservation, cookies, errors, and request limits. The 120-second external rewrite limit does not establish the function's request budget.

Use the repository's [HTTP request fixtures](../../api-tests/README.md) as executable request examples on the approved target. This milestone adds a source-traced handoff without a second route registry, generated server schema or exposed Swagger UI.

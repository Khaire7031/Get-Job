# Manual API tests

Open these `.http` files in VS Code with the REST Client extension. Set `baseUrl` for your local instance. Use a disposable database for job writes. Maven tests use a mocked Gmail client and do not require a running app.

| Fixture | What it exercises |
| --- | --- |
| `health/health.http` | Read-only `200` health check. |
| `job-posts/create-job.http` | Creates a fictional record with `201`, then reads it by UUID. Change the post URL when reseeding. |
| `job-posts/get-all-jobs.http` | Read-only listing with a JSON array. |
| `job-posts/get-job-by-id.http` | Set `jobId` to a disposable job UUID for a `200` JSON response. |
| `job-posts/negative-tests.http` | Unknown UUID `404`, malformed requests `400`, and duplicate URL `409` when the exact URL is seeded. The duplicate example can create a row when the URL is absent. |
| `email/send-email.http` | **Can send real email.** Use a mocked transport or a separately approved run with both inboxes controlled by the tester. |
| `email/negative-tests.http` | Exercises invalid paths that fail before Gmail. Run with Gmail disabled or mocked. |

## Job lifecycle fixtures

Use a fictional administrator bearer token and a disposable development database for
admin reads and writes. A candidate token only allows the candidate workflow. The
candidate and anonymous requests in the authorization fixture verify the access gates.

| Fixture | Expected behavior |
| --- | --- |
| job-posts/admin-retrieval.http | Full records including archived jobs and an ETag on detail |
| job-posts/admin-update.http | Replace a job with the current ETag, reject a stale version, reject a duplicate URL |
| job-posts/admin-status.http | Publish, reopen or close eligible jobs |
| job-posts/admin-archive.http | Archive and repeat with the returned ETag, verify public 404 and admin 200 |
| job-posts/admin-authorization.http | Anonymous 401 and candidate 403 |

Copy the UUID and quoted ETag from administrator detail or the latest successful
mutation. Refresh both when selecting another job. The public fixtures require no
token. Use the isolated fixtures with mail delivery mocked or disabled.
[Job API guide](../docs/04-build/job-management-api-guide.md)

## Multipart application

Copy the disposable job UUID to `jobId` in [send-email.http](email/send-email.http). The fixture sends exactly two parts, an `application/json` part named `application` and an `application/pdf` file named `resume`. REST Client includes [synthetic-resume.pdf](email/synthetic-resume.pdf) from the local directory. The PDF contains fictional content only. The resume limit is 5 MiB and the entire request limit is 6 MiB.

The application needs the job UUID, candidate name, one candidate mailbox, phone, and the JSON boolean `replySharingConsent: true`. Five profile URLs are optional. A successful response is plain-text `200` with `Application email sent successfully!`. API errors use `application/problem+json` and a stable `code`.

The fixture's fictional addresses are placeholders. If live testing is separately approved, substitute owner-controlled candidate and recruiter mailboxes and use a fictional development job. For other testing, rely on the automated Maven mocks. A local app configured with Gmail credentials uses the real transport.

## Reply-sharing disclosure

Show this disclosure before submission and require an explicit affirmative choice.

> I understand that this application is sent through Get Job Now and that recruiter replies may also be received by Get Job Now for application-related communication.

A candidate receives the application in CC when they are a separate recipient. Compatible clients may address replies to both the candidate and Get Job Now. Those replies can contain personal or confidential information and recipients can edit the addresses. Keep the endpoint private until the application has authentication, authorization, rate limits, abuse prevention, and the required privacy controls.

## Professional introduction examples

The send fixture has two requests that can send real email. The complete
example supplies education, institution, skills, experience summary,
certifications, and profile links. The minimal example exercises the original
required fields and omits optional professional information and profiles.
Both use fictional details and the same synthetic PDF.

Education and institution allow 150 characters each, experience summary allows
500, skills allow up to 12 entries of 60 characters each, and certifications
allow up to five entries of 150 characters each. Array entries must be nonblank
strings. The negative fixture includes an invalid professional-information
request that fails before the email service. Keep any locally customized
recipient or candidate address out of shared fixtures.

## Candidate registration

Use a controlled development instance with disposable PostgreSQL, an isolated
HMAC key, same-origin HTTPS, and mocked delivery. Keep live Gmail off. The
fixtures use a sample HTTPS base URL. Point all four to the same origin and
retain the Secure cookie in the client's cookie jar across requests.
Run registration, then submit the fictional email and the controlled OTP in
the same client. No password or challenge reference is submitted again.
Success returns 204 and clears the registration cookie.

Resend requires the original browser cookie and produces a generic 202 even
during cooldown. Use the latest OTP. To exercise recovery, use a separate
cookie jar and submit a new registration after cooldown, then verify with
the newly delivered OTP in that jar. The previous cookie is invalid for that
address. Complete one registration at a time in each browser. Reusing an OTP, omitting the
cookie, or using another browser produces generic invalid verification.
Use only fictional data. Do not paste cookies or OTPs into source control.

## JWT session fixtures

Use the same local TLS origin and cookie jar as the registration fixtures.
Activate a fictional candidate first. In `auth/login.http` run the CSRF
bootstrap before the named login request, then use the captured access token
in the bearer header. The refresh and CSRF cookies stay in the client's jar.
Use `auth/refresh.http` to rotate the refresh cookie once and capture the new
access token. Do not send a bearer header to refresh or logout.

Run `auth/logout.http` and verify that the access token formerly associated
with that family receives `401` in `auth/me.http`. For controlled replay
verification, keep the earlier refresh cookie only in an isolated test client,
rotate once and then present the earlier cookie with valid CSRF. Expect `401`,
then verify the replacement cookie and bearer token both fail. Re-bootstrap
CSRF after logout before testing a repeated logout. Use fictional inputs only
and avoid saving live tokens in fixture source.

## Google Sign-In fixtures

`auth/google-sign-in.http` and `auth/google-link.http` show the same-origin
requests and expected responses. A valid credential comes from the Google
Identity Services popup with the nonce issued to that browser. Keep the CSRF,
attempt and refresh cookies in the same browser and keep live credentials out
of fixture files. Use `auth/negative-tests.http` for request rejection checks.
[Google Sign-In setup](../docs/setup/google-sign-in-setup.md)

## AUTH-006 authorization fixtures

Use trusted local HTTPS and mocked Gmail. Start with the public job reads.
Log in as separately prepared fictional candidate and admin accounts using
`auth/login.http`. Supply their access tokens to the relevant fixtures in
memory. With the admin token, create a fictional public job and inspect it
using `auth/authorization.http`. Copy its UUID into the fixture variables.
With the candidate token, run `email/send-email.http` using the verified
candidate email and the synthetic resume. Then run the anonymous, role and
email mismatch negatives in `auth/authorization.http`. Bearer-only job and
application routes do not require the CSRF cookie. Login, refresh, logout and
Google flows still use their existing CSRF contracts.

### Password recovery fixtures

Use an isolated development instance with registration and JWT enabled, HTTPS
on the same origin for every request, and a single cookie jar. Run
[forgot-password.http](auth/forgot-password.http), optionally
[resend-reset-otp.http](auth/resend-reset-otp.http) after the cooldown, then
[verify-reset-otp.http](auth/verify-reset-otp.http) and
[reset-password.http](auth/reset-password.http). Each file bootstraps CSRF
through GET /api/auth/csrf. Send the returned X-CSRF-TOKEN alongside the
CSRF cookie. Allow the HTTP client to retain the Secure and HttpOnly reset
cookies and enforce their paths. Use a separate jar for missing-cookie cases
in [negative-tests.http](auth/negative-tests.http).

HTTP 202 acknowledges the request generically. Use the code captured by a
disposable fixture with mocked delivery. The example OTP is for demonstration.
After HTTP 200 on reset, sign in again with the new fixture password.

## Bulk ingestion and public review fixtures

Use only an approved isolated target for execution. Run the preview before
import, copy the committed UUID, and retrieve the administrator record for
its quoted ETag. Review and publish from the same fixture using the ETag
returned after each mutation.

| Fixture | Expected behavior |
| --- | --- |
| job-posts/bulk-import-preview.http | Advisory row outcomes and summary |
| job-posts/bulk-import.http | Partial success, private drafts and exact-URL retry behavior |
| job-posts/bulk-import-negative-tests.http | Authentication, request limits and protected fields |
| job-posts/review-public-content.http | Versioned review, draft 404, explicit publication and public detail |
| job-posts/public-content-negative-tests.http | Stale ETag, private contact text and personal profile rejection |

Generate the synthetic 1, 10, 50, 100 and 101-row inputs and the oversized
body locally with the command below. Output goes to the ignored evidence
directory. The generator makes no HTTP requests.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\api-tests\job-posts\New-SyntheticBulkFixtures.ps1
```

[Bulk job ingestion API guide](../docs/04-build/job-ingestion-api-guide.md)

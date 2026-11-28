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

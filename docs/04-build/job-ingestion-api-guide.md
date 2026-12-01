# Bulk job ingestion API

All three operations require a current administrator bearer session in the enabled development configuration. Administrative responses use Cache-Control: no-store. Production continues to expose health only.

| Method and path | Success |
| --- | --- |
| POST /api/admin/job-posts/import/preview | 200 with advisory row results |
| POST /api/admin/job-posts/import | 200 with row results and UUIDs for committed rows |
| PUT /api/admin/job-posts/{id}/public-content | 200 with the administrative record and new strong ETag |

## Preview and import

Send application/json with one top-level field, jobs. Its array must contain 1 to 100 rows by default. Operators can narrow the count using gjn.jobs.import-limit. The raw body cap is 2 MiB to bound JSON parsing and validation separately from the multipart limits. Each row takes the existing editable create fields. Omit status or supply the literal DRAFT. Server-owned fields and reviewed public fields are rejected. Optional values can be absent or null, except an explicitly supplied status must be DRAFT. If supplied, a deadline must be an ISO calendar date in YYYY-MM-DD form. Past dates can be saved as drafts and are checked again on publication.

```json
{
  "jobs": [
    {"companyName":"Example Labs","jobTitle":"Engineer","keySkills":["Java"],"postUrl":"https://example.com/jobs/engineering"},
    {"companyName":"Example Labs"}
  ]
}
```

This is an execution response for an unseeded source URL. Preview would return READY for row 1 with ready set to 1, created set to 0 and the job ID and status omitted.

```json
{
  "summary":{"total":2,"ready":0,"created":1,"invalid":1,"duplicate":0,"conflict":0,"failed":0},
  "results":[
    {"rowNumber":1,"outcome":"CREATED","jobId":"00000000-0000-4000-8000-000000000001","status":"DRAFT"},
    {"rowNumber":2,"outcome":"INVALID","errors":[{"field":"jobTitle","code":"required"}]}
  ]
}
```

| Outcome | Meaning |
| --- | --- |
| READY | Preview validated the row and found no duplicate |
| CREATED | Execution committed a new draft |
| INVALID | The row was rejected before persistence. Inspect errors for field paths and codes |
| DUPLICATE_EXISTING | The first valid occurrence matched an exact stored URL at the start of processing |
| DUPLICATE_IN_BATCH | An earlier valid row already claimed that same exact URL in this batch |
| CONFLICT | Execution detected a competing write after the initial lookup |
| FAILED | Execution rolled back the row after a persistence constraint rejection |

Results are in input order and number rows from one. The duplicate counter combines the two DUPLICATE outcomes. Conflicts have their own counter. INVALID codes include expected_object, draft_required, unsupported_field_or_type, required, size, format, invalid_contact and invalid_date. A failed constraint returns persistence_constraint. A batch with only row rejections still receives 200.

An invalid earlier row leaves its URL available. A valid first occurrence claims it even when that occurrence was already stored or fails during execution. Preview makes no writes, sends no email and reserves no uniqueness. Execution always repeats validation and duplicate lookup. Exact non-null URLs are safe to retry without overwriting existing records. Null URLs may create another draft on every retry. Tracking parameters, short links, alternate LinkedIn URLs and similar descriptions are outside exact matching. Company name and title do not identify an opening. No request-level idempotency key or exactly-once replay receipt is available.

Request errors use Problem Details. Malformed envelopes, duplicate JSON keys or trailing JSON return 400 invalid_import_request. Empty and excessive row counts return 400 invalid_batch_size. Oversized bodies return 413 import_too_large. Unsupported content types return 415 unsupported_media_type. Missing or inactive authentication returns 401, and insufficient role returns 403. An unexpected failure returns a sanitized 500 internal_error and can follow earlier committed rows. Refresh administrator data or preview again before deciding which rows to resubmit, especially when some rows lack source URLs.

## Public review

Send application/json and the latest strong If-Match, including quotes around the version. Description and instructions are required plain text, capped at 4,000 and 2,000 characters. The application and company links are optional and limited to 2,048 characters. Omission or null clears the corresponding reviewed URL. Review preserves raw administrative content and job status.

```json
{
  "publicJobDescription":"Build Spring services with the platform team.",
  "publicApplicationInstructions":"Submit a resume through the hiring portal.",
  "publicApplicationUrl":"https://careers.example.com/jobs/engineer",
  "publicCompanyUrl":"https://example.com/careers"
}
```

Review errors include 400 invalid_fields, invalid_request or invalid_job_version, 404 job_not_found, 409 invalid_job_transition for archived jobs, 412 stale_job, 422 unsafe_public_content, and 428 job_version_required. On 412, reload administrator detail, review the latest source, and submit again with the current ETag.

Candidate-facing detail includes approved fields only on a publicly eligible job. The public list retains its existing summary shape. Absent approved fields are omitted. Clients should render reviewed text as plain text and apply safe external-link handling. Links require HTTPS, a qualified ASCII hostname and a conservative path. User-info, custom ports, queries, fragments and escaped paths are rejected. LinkedIn recognition uses exact hosts and role-appropriate company or job paths. Reviewed company, career and ATS links can use other eligible hostnames. The server never fetches them or resolves redirects. Administrator approval records editorial review. Destination ownership, DNS, any later redirects and safety beyond the syntax checks remain unverified. Reviewers should confirm the destination through their normal sourcing process.

Common contact patterns, documented recruiter names, control characters, URL-shaped text and executable markup are screened conservatively. Some harmless text can fail these checks. Automated checks cannot determine whether every named party or sentence is private. Reviewers should remove private instructions and sensitive information even when the API accepts the text. Every ordinary job replacement clears the prior review. A DRAFT requires the existing explicit status transition before any public exposure.

## Owner review workflow

Treat a network interruption or a missing import response as an unknown outcome. Earlier rows may have committed, including when a system error prevents delivery of a summary. Keep the original row order and the submitted request in the administrator's local workflow. Refresh the existing drafts and run preview again before selecting rows to resubmit. An exact non-null source URL supports reconciliation even after a lost response. Review null-URL rows manually against existing drafts, because preview may still report READY for a previous commit.

A future UI should flag omitted source URLs before execution, explain that a retry can create more drafts, and show results alongside the original row numbers. Require deliberate resubmission for an ambiguous response. A server-generated row warning can be introduced with a versioned client contract. Durable request-level idempotency remains a separate requirement.

## Large-batch deployment and UX follow-up

Two 100-row service trials took about 57 seconds to import on the disposable database. Before enabling imports in a hosted environment, verify the HTTP client timeout, hosting request-duration limit and reverse proxy timeout using the actual deployment path. Show that an import is in progress and prevent duplicate submissions. Explain that an interrupted response can follow partial commits and require administrators to reconcile existing drafts before deliberately retrying. Flag null source URLs before submission and provide guidance for splitting large batches if the deployment cannot reliably accommodate them.

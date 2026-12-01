# Job management API guide

| Method and route | Access | Success |
| --- | --- | --- |
| GET /api/job-posts | Public | 200 array of public jobs |
| GET /api/job-posts/{id} | Public | 200 public job |
| POST /api/job-posts | Administrator | 201 complete job and ETag |
| GET /api/admin/job-posts | Administrator | 200 array of complete jobs |
| GET /api/admin/job-posts/{id} | Administrator | 200 complete job and ETag |
| PUT /api/admin/job-posts/{id} | Administrator | 200 complete job and ETag |
| PATCH /api/admin/job-posts/{id}/status | Administrator | 200 complete job and ETag |
| DELETE /api/admin/job-posts/{id} | Administrator | 204 with ETag and empty body |
| POST /email/send | Candidate | Existing multipart application contract |

Existing job reads also support HEAD. Use same-origin HTTPS in development. Administrative requests require a current administrator access token in the Authorization bearer header. Successful administrative job responses use Cache-Control no-store. Public detail returns the same 404 for all hidden and missing jobs.

## Writes

POST and PUT require nonblank companyName and jobTitle. Both accept the existing source, company, job, recruiter and application fields in camel case. Text descriptions, application instructions and raw post text allow up to 30,000 characters including line breaks and tabs. Single-line text is limited to 240 characters without controls or Unicode format characters. URLs must be HTTP(S), with a valid host and no userinfo or percent-encoded ASCII controls, and must fit 2,048 characters including after ASCII encoding. Mailboxes must contain one bare valid address. Skills and hashtags accept up to 100 nonblank strings each with a limit of 120 characters per entry. Additional contacts accept up to 25 objects with optional name, designation, linkedinUrl, email and contactType. Unknown fields including id, version, createdAt and updatedAt are rejected.

POST accepts optional status ACTIVE or DRAFT. Omitted or null status defaults to ACTIVE for compatibility. PUT fully replaces all editable fields and preserves status, id and createdAt. Omitted or explicit null optional fields clear the stored value. A cleared collection is saved as the historical JSON text `"null"` and an empty array is saved as `"[]"`. PATCH accepts only an object with a status string. See the [lifecycle matrix](../03-design/job-management-architecture.md#lifecycle).

Pass the current detail or mutation ETag in If-Match for PUT, PATCH and DELETE, for example `If-Match: "3"`. The API accepts one quoted nonnegative numeric version. Missing preconditions produce 428 job_version_required. Malformed preconditions produce 400 invalid_job_version. Fetch the detail again after 412 stale_job and reconcile the current record before retrying. Repeated archival with the latest ETag returns 204 without another write. Unknown UUIDs return 404 job_not_found. Duplicate exact URLs produce 409 duplicate_job. Disallowed transitions produce 409 invalid_job_transition. Publication eligibility failures produce 422 job_not_publishable. Invalid inputs return 400 with a stable problem code. Authentication and authorization failures return 401 and 403 respectively.

## Responses

The administrative JSON retains the 39-field job contract, including raw source and recruiter data. The three JSON-text collections remain strings in this response for compatibility. Use the detail or mutation response header for the version. Timestamps represent the stored local date-time values without a zone suffix.

The public list and detail return the same allowlist. Suppressed scalar fields are null, and missing or invalid skills produce an empty array. Display job content as text. Treat absent information as unavailable. The following is a synthetic public job.

```json
{
  "id": "00000000-0000-4000-8000-000000000001",
  "jobTitle": "Platform Engineer",
  "companyName": "Example Labs",
  "companyLinkedinUrl": "https://www.linkedin.com/company/example-labs/",
  "location": "Remote",
  "workMode": "Hybrid",
  "employmentType": "Full time",
  "experience": "Entry level",
  "salary": null,
  "domain": "Engineering",
  "keySkills": ["Java", "PostgreSQL"],
  "postUrl": "https://www.linkedin.com/jobs/view/1234567890/",
  "applicationDeadline": "2099-05-01",
  "status": "ACTIVE",
  "createdAt": "2026-12-01T10:00:00",
  "updatedAt": "2026-12-01T10:30:00"
}
```

Use the existing email application workflow for eligible authenticated candidates. See the [HTTP fixtures](../../api-tests/README.md).

## Bulk ingestion and reviewed content

The three administrator operations for preview, draft import and public content review are documented separately. The administrative response retains the existing fields and includes reviewed fields when present. Public detail may include reviewed text and links after publication. Public list remains a compact summary. See [Bulk job ingestion API](job-ingestion-api-guide.md).

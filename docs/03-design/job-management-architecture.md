# Job management architecture

GJN-JOB-001 extends the existing controller, service, repository and bearer-token authorization chain. The filter checks the current account, role and session on every protected request. Administrator job mutations use the same bearer-only model as job creation. Cookie-backed authentication operations retain CSRF validation. Job routes are development-only. Production is health-only.

The controller validates write DTOs and renders separate public and administrative DTOs. The service owns replacement, lifecycle eligibility and archival. The repository persists through transactions and uses the existing PostgreSQL URL uniqueness constraint. Public listing and detail share one projection and one visibility predicate. The application email service already uses that predicate and obtains its recipient from the stored job. Archival blocks submissions that check eligibility after the archive commits. A request already past that check can still be in flight with Gmail.

## Lifecycle

| Current | Valid changes |
| --- | --- |
| DRAFT | ACTIVE, ARCHIVED |
| ACTIVE | CLOSED, EXPIRED, ARCHIVED |
| CLOSED | ACTIVE, ARCHIVED |
| EXPIRED | ACTIVE, ARCHIVED |
| ARCHIVED | Terminal |
| Unknown or null legacy status | Explicit archival |

Requests for the current status with the current ETag succeed without changing the timestamp or version. Matching existing status is case-insensitive. New statuses are written in uppercase. DELETE uses the ARCHIVED transition and keeps the complete record. Archived records cannot be edited or reopened.

Publication requires public visibility and a safe title and company name. A supplied deadline must be an ISO calendar date on or after the current UTC date. A replacement that leaves an ACTIVE job publicly visible also runs the publication check. Legacy visibility treats null, blank, PUBLIC and ANYONE as public. Existing ACTIVE rows remain governed by this visibility policy. No periodic deadline processing is included.

Omitting status on creation retains ACTIVE for compatibility. An explicit DRAFT allows review before publication. An explicit ACTIVE must meet publication requirements. Requests using the omitted-status default can still create an ACTIVE private record, as before. A future change to draft-by-default requires owner review.

## Recruiter privacy

The public projector accepts short label-shaped values, rejects contact cues and suppresses labels containing recognized structured recruiter and poster names, including names parsed from additional contacts. Digits, email and URL delimiters, and markup syntax are excluded from labels. The public skills array contains filtered string entries only. The date and LinkedIn fields have separate format and path checks. URLs must be query- and fragment-free LinkedIn company pages whose slug matches the safe company label, or numeric LinkedIn job listing URLs. The application makes no request to these URLs.

Descriptions, project names, application instructions and arbitrary website, source and application URLs require a separately reviewed public-safe representation before release. The service preserves the original values for administrators. External LinkedIn pages can independently disclose their authors or contacts. Label screening can suppress legitimate values, including numeric experience and salary, and cannot reliably recognize unstructured names, obfuscated contacts or instructions phrased as ordinary labels. Treat concentrated free-form or personal content as private and use controlled values for public job labels. Existing records can return null for suppressed title or company labels.

Job application quotas and replay protection under GJN-APP-003 remain production activation blockers. See the [production readiness assessment](../security/authentication-production-readiness.md).

## Reviewable ingestion

The bulk APIs share creation validation and create drafts through the same job lifecycle. Public content follows a dedicated versioned review operation. Ordinary replacement clears the review. Explicit status transition remains the publication step, including for imported drafts. Existing jobs can continue using the historical projection without reviewed content. See [Job ingestion architecture](job-ingestion-architecture.md).

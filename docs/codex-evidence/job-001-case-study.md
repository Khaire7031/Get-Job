# Secure Job Management with Optimistic Concurrency and Recruiter Privacy

## Problem and expected value

Administrators need to keep job listings current without losing work, deleting useful history, or publishing recruiter contacts. Conditional editing helps administrators resolve conflicting changes explicitly. Archival preserves the record while removing the opportunity from candidate discovery. A public-safe projection gives candidates enough structured information to evaluate an opportunity and keeps recruiter data within the administrative and application workflows. These are expected product benefits. No productivity or trust impact has been measured.

## Codex contribution and owner decisions

Codex extended the existing job service and bearer authorization chain with full replacement, lifecycle transitions, and archive operations. V9 initializes stored row versions. JPA optimistic locking and the HTTP ETag contract handle simultaneous writes, and the existing unique URL constraint handles insert and update races. Separate administrative and public DTOs preserve the established administrator contract and limit public fields. Codex added focused HTTP, service, application and PostgreSQL tests and reviewed their assertions with the owner-approved isolation policy.

The owner retained the backward-compatible ACTIVE default and approved explicit draft creation, terminal archival, conservative public projection, and production health-only behavior. The planned administrator UI should create drafts explicitly and publish after review. The milestone record contains the actual verification and run history. [Verification and owner review](GJN-JOB-001.md)

The public OpenAI Build Week rules ask entrants to explain Codex's contribution and their own decisions and provide a working project for judging. The eight-stage evidence map remains a project convention. Eligibility and submission requirements for this project's intended event still need confirmation. [OpenAI Build Week official rules](https://openai.devpost.com/rules)

## Verification

All 28 distinct PostgreSQL scenarios passed across the full run and a focused two-case retry. The original full run recorded one assertion failure in a historical Flyway target, which was corrected and reverified. The race tests exercised stale replacements, status updates and edit-versus-archive against the real database. Final inventory found zero generated schemas. Final offline verification passed 314 Maven tests, including 126 authentication tests, and 20 SQLite importer checks. [Full verification record](GJN-JOB-001.md)

## Reproducible demonstration

Use the synthetic HTTP fixtures on a disposable development environment with mocked external services. Use a fictional administrator and keep the access token out of the recording.

1. Create a DRAFT and capture its UUID and current ETag.
2. Publish it using PATCH with that ETag and capture the replacement ETag.
3. Open the public response and show the skills array and screened fields.
4. Open the administrative response and show the full contract using synthetic contacts.
5. Replace the job using its current ETag. Record the newer ETag.
6. Replay the prior PUT and show HTTP 412 with code stale_job.
7. Archive using the current ETag and show HTTP 204.
8. Request public detail and show HTTP 404, then request administrative detail and show the same UUID with ARCHIVED.

[Fixtures](../../api-tests/README.md) · [Wire contracts](../04-build/job-management-api-guide.md)

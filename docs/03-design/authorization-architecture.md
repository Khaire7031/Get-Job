# API authorization

AUTH-006 implements the owner-approved `CANDIDATE` and `ADMIN` roles.
Public registration is candidate-only. The owner CLI is the sole role
transition in this milestone. There is no public role-management API.

| Route | Anonymous | Candidate | Admin |
| --- | --- | --- | --- |
| GET /health | Allowed | Allowed | Allowed |
| GET or HEAD /api/job-posts and /api/job-posts/{id} | Public job view | Public job view | Public job view |
| POST /api/job-posts | 401 | 403 | Create and return complete job |
| GET or HEAD /api/admin/job-posts and /api/admin/job-posts/{id} | 401 | 403 | Complete job records, no-store |
| PUT or DELETE /api/admin/job-posts/{id} and PATCH /api/admin/job-posts/{id}/status | 401 | 403 | Conditional job mutation |
| POST /email/send | 401 | Submit eligible application | 403 |

The matrix applies to the development profile. Protected APIs require both
existing registration and JWT activation flags. Public job reads are
available in development independently of those flags. Production remains
health-only. Google Sign-In and live OTP delivery default to off.
The legacy development bypass was removed.

The filter chain validates the JWT and resolves the current account and
session on every protected request. Role claims supplied by a caller do not
determine permissions. Invalid or inactive sessions receive the existing
401 problem response. Authenticated callers without the required role
receive the existing 403 problem response. Administrator job operations and application
submission accept an Authorization bearer header only. They do not use
refresh cookies as credentials and are exempt from cookie CSRF checks.
Cookie-backed auth operations retain the current CSRF protections. CORS
continues to limit operations to same-origin clients.

## Job data

Public reads and applications require ACTIVE status and a public visibility
value of PUBLIC or ANYONE, or an unspecified visibility on a legacy active
record. The public detail route returns 404 for unavailable jobs. The
[job management architecture](job-management-architecture.md) defines the richer
public allowlist, recruiter privacy policy and lifecycle.

## Candidate applications

The multipart contract and explicit reply-sharing consent remain in place.
`candidateEmail` is a required compatibility field and must match the
verified account under trimmed, case-insensitive comparison.
`candidateName` remains a required compatibility field but the account
name replaces it before Gmail delivery. The verified email and account name
provide the candidate context for the message, CC and Reply-To. The only
recruiter recipient comes from the stored job's HR email. Profile data and
the resume are used for composition and delivery. Candidate profiles,
resume storage, application history and per-day limits are future milestones.

[Owner provisioning guide](../setup/admin-provisioning-guide.md)

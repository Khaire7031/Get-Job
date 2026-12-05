# API authorization

Each account has one persisted role, `CANDIDATE`, `HR` or `ADMIN`.
Public password and Google registration create candidates only. The owner CLI
promotes eligible verified candidates to Admin, revokes their sessions and
audits the transition in one transaction. There is no public role-management
API. HR accounts cannot sign in or use sessions.

| Route | Anonymous | Candidate | HR | Admin |
| --- | --- | --- | --- | --- |
| GET /health | Allowed | Allowed | Allowed | Allowed |
| GET or HEAD /api/job-posts and /api/job-posts/{id} | Public job view | Public job view | Public job view | Public job view |
| POST /api/job-posts | 401 | 403 | 401 | Create and return complete job |
| GET or HEAD /api/admin/job-posts and /api/admin/job-posts/{id} | 401 | 403 | 401 | Complete job records, no-store |
| PUT or DELETE /api/admin/job-posts/{id} and PATCH /api/admin/job-posts/{id}/status | 401 | 403 | 401 | Conditional job mutation |
| GET or PUT /api/candidates/me/profile | 401 | Own profile | 401 | 403 |
| POST /email/send | 401 | Submit eligible application | 401 | 403 |

The matrix applies to the development profile. Protected APIs require both
existing registration and JWT activation flags. Public job reads are
available in development independently of those flags. Production defaults to
health-only. The explicitly enabled candidate beta permits candidate
authentication through the trusted proxy and keeps business APIs disabled.
Google Sign-In and live OTP delivery default to off.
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

## HR onboarding

The future lifecycle starts with an Admin invitation, then email verification,
submission of company and recruiter information, Admin approval and activation.
The account role identifies the user's role, account status controls general
eligibility, and recruiter approval controls recruitment access. Active account
status alone grants no HR access.

Bind each expiring, single-use invitation to the intended verified email and
company. Consume it atomically after verifying the recipient. Store recruiter
approval and company association separately from credentials. Future HR job
queries must scope access to drafts they own or jobs an Admin assigns to them.
Applicant access requires an explicit application to an authorized job.
Publication remains an Admin action. Candidate profiles remain owner-scoped.
Suspension or role changes must revoke affected sessions and produce a
sanitized audit event. Invitation delivery, recruiter profiles, approvals and
assignment workflows are future work.

## GJN-ADMIN-002 production gates

- Provision a verified dedicated Admin account using the trusted owner workflow.
  Keep the owner's candidate account separate.
- Enforce MFA enrollment and verification before issuing privileged sessions.
  Define step-up and verified recovery with factor replacement, notification
  and session revocation.
- Scope database grants separately for provisioning and runtime. Verify the
  exact account, session, job and audit operations each role needs.
- Define shorter privileged session lifetimes and revocation after password
  reset, MFA change, role change or suspension.
- Audit provisioning, MFA and recovery, role and status changes, and sensitive
  Admin operations using only the identifiers and metadata needed for review.
- Verify restricted-runtime behavior and rollback in isolation. Obtain owner
  approval for controlled production activation and live acceptance.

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
the resume are used for composition and delivery. Resume storage, application
history and per-day limits are future milestones.

[Owner provisioning guide](../setup/admin-provisioning-guide.md)

---
name: gjn-security-review
description: "Perform a defensive Get Job Now security or privacy review for auth, admin/public APIs, uploads, email or integrations. Use for requested risk and readiness analysis, excluding unrelated editorial work."
---

# gjn-security-review

Trace trust boundaries from request and current account/session authorization through persistence and public projection. Review JWT, CSRF/CORS, rate limits and replay where applicable. Inspect input, query and URL handling, resource bounds, uploaded files, recruiter and candidate data, error diagnostics and production fail-closed behavior.

Use static inspection and authorized safe local checks. Preserve [repository approval rules](../../../AGENTS.md) and keep secrets out of output. Use the [authentication security review](../../../docs/security/authentication-security-review.md) and [production readiness gates](../../../docs/security/authentication-production-readiness.md) for relevant areas.

Report evidence, severity, affected path, conditions, minimal remediation and verification. Separate confirmed findings from residual risks and unverified assumptions. Finish by stating the limits of the review.

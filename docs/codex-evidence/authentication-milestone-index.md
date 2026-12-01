# Authentication milestone index

The owner selected email/password and Google Sign-In, six-digit email proof, JWT access with rotating opaque refresh sessions, owner-controlled admin provisioning and password recovery. The project retained an explicit production route gate and used separate review checkpoints for offline implementation, disposable PostgreSQL, live acceptance and publication.

| Milestone | Scope and published reference | Recorded verification | Status |
| --- | --- | --- | --- |
| [AUTH-001](GJN-AUTH-001.md) | Design and initial threat model. Review baseline b409e3f, evidence published in 78198f7. | Source and design assessment. | Complete |
| [AUTH-002](GJN-AUTH-002.md) | User/identity model, candidate registration and Argon2id. Published in 78198f7. | 156 Maven, 22 auth. | Complete |
| [AUTH-003](GJN-AUTH-003.md) | Email OTP, persistent limits and browser binding. Published in 78198f7. | Final corrected run 178 Maven, 44 auth. | Complete |
| [AUTH-004](GJN-AUTH-004.md) | Short-lived JWT, digest-only rotating refresh, logout and current user. Published in 78198f7. | 200 Maven, 66 auth. | Complete |
| [AUTH-005](GJN-AUTH-005.md) | Google sign-in, explicit linking and non-authoritative mailbox proof. Published in b639e61. | 221 Maven, 87 auth and a successful 14-scenario PostgreSQL run after isolation approval. | Complete |
| [AUTH-006](GJN-AUTH-006.md) | Owner CLI, role guards, minimal public jobs and candidate identity. Published in 5ae3f47. | 244 Maven, 106 auth. 18 distinct PostgreSQL scenarios across full and focused runs. | Complete |
| [AUTH-007](GJN-AUTH-007.md) | Recovery OTP and reset grant, atomic session revocation and admin audit. Published in ed86276. | 263 Maven, 125 auth. 24 distinct PostgreSQL scenarios across two runs. | Complete |
| [AUTH-008](GJN-AUTH-008.md) | Final review and readiness documentation. Reviewed ed86276. | Final offline regression, source findings, frontend guide, live plan and production gates. | Complete at publication |

Publication of AUTH-008 completes all eight authentication foundation
milestones. The owner approved continued local product development.
Offline verification and prior disposable PostgreSQL evidence support
that decision. Live acceptance remains pending. Production authentication
activation is unapproved, and production remains health-only.

Historic evidence records original designs and superseding corrections. Use the current frontend guide for wire contracts and cookie handling. [Frontend guide](../04-build/frontend-authentication-integration-guide.md)

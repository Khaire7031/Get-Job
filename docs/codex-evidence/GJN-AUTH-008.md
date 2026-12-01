# GJN-AUTH-008 | Final authentication review evidence

Reviewed main at ed86276c61a2eb8385114d4998116c880706e90c on 1 December 2026. The worktree and index were clean on entry. No applicable AGENTS.md was found in the project or checked parents. Reviewed AUTH-001 through AUTH-007, current security filters, auth controllers and services, migrations V1-V8, configuration, packaging and offline/disposable test evidence.

## Outcome

The local authentication foundation is implemented and verified. Production still serves only health routes. The source review identified data-dependent timing paths, a candidate application quota gap and operational rate-limit risks. Historical provider credential rotation and revocation remain unconfirmed. No confirmed Critical or High code defect called for a runtime change. No code, dependencies, tests, or migrations changed in this milestone.

Timing was reviewed through the HTTP and storage paths. A disposable local PostgreSQL/server environment was unavailable in this workspace. No local timing measurements, remote PostgreSQL tests, migrations, OAuth requests, live mail or acceptance actions were run. The live plan describes a bounded synthetic timing assessment with an inconclusive outcome for noisy samples.

## Verification

| Check | Result |
| --- | --- |
| Maven clean verify -o | 263 passed, including 125 auth tests. Zero failures, errors or skips. |
| SQLite importer RegressionTest | 20 passed, including 6 transaction/lock, 7 snapshot and 7 destination checks. |
| JaCoCo overall | 96.10% line, 91.39% branch. |
| JaCoCo authentication | 96.66% line, 92.20% branch. |
| JaCoCo recovery service and controller | 98.17% line, 99.05% branch. |
| PostgreSQL integration | AuthPostgresIT compiled offline. AUTH-007 remains the applicable runtime evidence. |
| Java and artifact | Compiled for Java 17. JAR contains V1-V8, auth classes and reset template. No packaged credential or marker file found. |
| Migration integrity and whitespace | Published migrations match ed86276. Git whitespace checks passed. |

AUTH-005 recorded a complete 14-scenario pass on approved disposable PostgreSQL. AUTH-006 recorded 17 passes and one timeout in the 18-case full run. One focused run hit a connection reset, then the subsequent focused run passed. AUTH-007 recorded 16 passes and eight execution errors in the 24-case full run. Its focused run passed all nine, including the eight affected cases and the enhanced V8 migration check. There were 24 distinct successes across the two AUTH-007 runs. Cleanup confirmed zero generated schemas. [AUTH-005](GJN-AUTH-005.md) | [AUTH-006](GJN-AUTH-006.md) | [AUTH-007](GJN-AUTH-007.md)

## Human review and contributions

The owner set the product auth requirements, approved the pinned disposable isolation policy, separately approved verification and publication milestones, and preserved live acceptance and production changes as owner gates. Codex implemented and tested the auth milestones, prepared fixtures, verified the separately approved database runs, and documented interrupted execution and corrective test changes. For AUTH-008, Codex reviewed source and published evidence, drafted the integration and acceptance documentation, and ran offline verification. The owner approved publication of the six documents and continued local product development.

Key lessons are to distinguish source findings from measured effects, preserve an independently verified database boundary, report interrupted runs separately, and keep a session check in the authorization path so revocation is effective on subsequent requests. The frontend must serialize refresh across tabs because replay handling is part of the server's security policy.

## Owner publication decisions

- Treat the historical Gmail OAuth exposure as a high-priority unresolved requirement. Confirm provider-side revocation and rotation before further live Gmail use or production activation.
- Retain the medium OTP timing finding. Run the bounded synthetic assessment during controlled authentication acceptance. Current evidence does not rule out timing enumeration.
- Track application email quotas and replay protection under GJN-APP-003 and require both before public application email activation.
- Verify trusted proxy configuration, forwarded client identity and shared-IP behavior before production activation.
- Retain Argon2id parameters and measure resource consumption in the intended deployment environment.
- Track cross-tab single-flight refresh, lost refresh responses and session recovery in frontend integration. Preserve server-side replay protection.

Local GJN-JOB-001 development is approved as the next phase. Live acceptance
and the production gates remain open, and production stays health-only.

[Milestone index](authentication-milestone-index.md) | [Findings](../security/authentication-security-review.md) | [Readiness](../security/authentication-production-readiness.md) | [Frontend guide](../04-build/frontend-authentication-integration-guide.md) | [Live plan](../testing/authentication-live-acceptance-plan.md)

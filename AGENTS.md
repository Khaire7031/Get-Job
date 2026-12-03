# Repository instructions

## Milestone evidence

- Consider the business and engineering roles relevant to the change. Record user stories, acceptance criteria and the evidence that verifies each.
- Record actual Codex contributions, human decisions, commands, outcomes, failed attempts, corrections and remaining blockers in the milestone evidence. Distinguish expected impact from measured results.
- Keep shared evidence sanitized. Store reviewed private prompts, session references and supporting reports under the ignored `.codex-evidence-local/` directory. Keep credentials, private markers and raw sensitive logs out of evidence.
- Update the master evidence index. Preserve earlier milestone records and use verified publication references only.
- Stop for required owner approvals before protected integration, live acceptance, deployment or publication.

## Repository workflow

- Get Job Now uses Java 17, Spring Boot, PostgreSQL and Flyway. Inspect source, build files and current repository docs before assuming behavior. Treat published Flyway migrations as immutable. Keep production health-only unless a separately approved milestone changes that gate.
- Before introducing a Flyway migration, identify and stop the managed development backend. Keep it stopped while editing and building the migration so DevTools cannot trigger an early Flyway run. Restart it from a verified packaged JAR with DevTools restart disabled only after the required owner approval and development target verification.
- Require explicit current-task owner approval before remote PostgreSQL operations, live email or Google authentication, administrator provisioning, credential rotation, certificate trust changes, destructive filesystem changes, production configuration changes, deployment, Git staging, committing or pushing, unapproved dependency installation, or major architecture changes. A skill invocation or earlier milestone approval grants no additional permissions. Preserve platform safeguards and stop if mandatory isolation fails.
- Use only relevant repository skills under `.agents/skills/`. Requirements analysis scopes behavior, implementation changes approved behavior, QA verifies, security reviews risk, PostgreSQL verifies approved database scenarios, competition evidence records actual work, and Git publication handles approved Git actions. The milestone prompt supplies the feature scope, acceptance criteria and approval.
- If skills are unavailable, follow these policies and consult README, the relevant design and testing documents, the PostgreSQL isolation plan or master evidence index as applicable. See the [development workflow guide](docs/04-build/codex-development-workflow.md).

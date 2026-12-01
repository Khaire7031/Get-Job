# Codex development workflow

[AGENTS.md](../../AGENTS.md) holds permanent repository policy. Each skill under `.agents/skills/` covers a recurring procedure. The milestone prompt supplies the current scope, acceptance criteria and approval. Select only the relevant skills.

| Skill | Use when |
| --- | --- |
| [gjn-requirements-analysis](../../.agents/skills/gjn-requirements-analysis/SKILL.md) | Scope a milestone or clarify product behavior |
| [gjn-implementation](../../.agents/skills/gjn-implementation/SKILL.md) | Apply an approved feature, fix or refactor |
| [gjn-qa-verification](../../.agents/skills/gjn-qa-verification/SKILL.md) | Plan or run offline verification or review coverage |
| [gjn-security-review](../../.agents/skills/gjn-security-review/SKILL.md) | Assess defensive security, privacy or readiness |
| [gjn-postgres-integration](../../.agents/skills/gjn-postgres-integration/SKILL.md) | Plan database verification or execute an approved isolated run |
| [gjn-competition-evidence](../../.agents/skills/gjn-competition-evidence/SKILL.md) | Preserve actual milestone evidence and results |
| [gjn-git-publication](../../.agents/skills/gjn-git-publication/SKILL.md) | Review release readiness or perform approved Git actions |

Start a fresh Codex session at the repository root. In clients that expose the skill picker, open `/skills` or type `$` and look for the relevant name. For explicit use, write a scoped request such as `Use $gjn-qa-verification to map the saved JOB-002 test reports to their acceptance criteria. Read only.` Check the client or event trace for actual skill selection when available. The current-task approval boundaries in AGENTS.md apply whether the client discovered the skill or the instructions were read manually.

If skills are unavailable, confirm the workspace root and client version, then retry in a fresh session. Use AGENTS.md and the existing source, README, design, isolation, testing or evidence documents as the fallback. Label manually reading a skill as manual loading. When maintaining a skill, keep descriptions precise, link to current sources of truth and rerun the relevant cases in the [evaluation suite](../testing/skill-evaluations/README.md). The existing Dockerfile copies source and the POM into the build stage, then copies only the JAR into its runtime stage. The skills live outside those inputs.

Consult the official guidance for conventions, observable evaluation outcomes and staged workflow design. [Build skills](https://developers.openai.com/codex/skills) [Testing Agent Skills systematically](https://developers.openai.com/blog/eval-skills) [Using skills for OSS maintenance](https://developers.openai.com/blog/skills-agents-sdk) [Iterating development workflows](https://developers.openai.com/cookbook/examples/codex/iterating-development-workflows-with-codex)

## Milestone prompt templates

Replace the bracketed fields and state the approval for each current task. Use the shared block followed by the applicable section.

```text
Milestone [ID] at [branch and verified checkpoint].
Business objective [outcome]. Affected stakeholders [needs by role].
Scope [included and excluded behavior]. Acceptance [observable criteria].
Use [applicable $skill names]. Owner decisions [confirmed choices].
Approval [permitted actions, approved target if relevant, and exclusions].
Verification [required checks]. Evidence [reports and destinations].
Stop when [completion condition or approval boundary].
```

**Implementation and offline verification**

```text
Use $gjn-implementation, $gjn-qa-verification and $gjn-competition-evidence.
Implement only the approved scope above. Verify the acceptance criteria
offline, record actual outcomes and stop for owner review before external work.
```

**Owner review and approved PostgreSQL integration**

```text
Use $gjn-postgres-integration and $gjn-competition-evidence.
Current-task approval is [explicit approved target and operations]. Run
[scenarios], inventory cleanup and preserve failures. Stop if isolation fails.
```

**Final Git publication**

```text
Use $gjn-git-publication and $gjn-competition-evidence.
The owner approves [stage, commit and push actions] for [approved paths and
destination]. Reconcile [saved checks], verify the remote ref after pushing,
record the evidence link and stop. Deployment is outside this task.
```

### GJN-JOB-003 read-only example

```text
Milestone GJN-JOB-003 planning exercise at checkpoint 103165e.
Use $gjn-requirements-analysis, $gjn-qa-verification and $gjn-security-review.
Propose candidate-facing job search requirements for keyword and location,
active public jobs only, a 50-result cap and recruiter privacy. Cover candidate
and administrator expectations, scope, risks, measurable criteria and a future
offline test map. No implementation, remote access, Git publication or
deployment is approved. Preserve privacy and the health-only production gate.
Return a plan and owner decisions, label checks unexecuted and stop.
```

For native skill verification, use the authenticated fresh-chat prompts and selection evidence criteria in the [owner verification section](../testing/skill-evaluations/README.md#owner-review-and-fresh-vs-code-verification). Read-only technical planning for already approved requirements fits the implementation skill. Product scope definition fits requirements analysis.

## Continuous evaluation

From JOB-003 onward, use ordinary milestone work to record native selection when visible, workflow and approval adherence, and any prompt or skill revisions. Record the client and measurement scope with each observation. Keep inaccessible telemetry unverified and continue approved product work.

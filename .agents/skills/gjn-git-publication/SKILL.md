---
name: gjn-git-publication
description: "Review Get Job Now publication readiness or perform explicitly approved staging, committing and pushing. Use for commit preparation and remote verification, excluding ordinary feature implementation."
---

# gjn-git-publication

Read [repository policy](../../../AGENTS.md). A readiness review is read-only. Verify current-task authorization for each requested stage, commit and push action, and confirm branch, HEAD and remote destination. Inspect the worktree and entire intended diff, preserve unrelated changes, reconcile applicable acceptance reports and preserve published migration integrity.

Stage only approved paths. Inspect the entire staged diff and check whitespace, sensitive paths, and secrets including credentials, tokens, OTPs, private markers, certificates, resumes, recruiter or candidate data and raw logs. Confirm private evidence is excluded. Stop on an unresolved finding. Use normal commits and non-force pushes only. Preserve history and existing server protections. Deployment is a separate operation.

Verify the published remote ref against local HEAD and report message, hashes, file count, destination, checks, push and final worktree status. Distinguish local scans from server-side checks actually observed. Add verified references to the [evidence index](../../../docs/codex-evidence/master-evidence-index.md) without circular commit references.

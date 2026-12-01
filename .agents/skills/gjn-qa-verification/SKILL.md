---
name: gjn-qa-verification
description: "Plan or run Get Job Now offline tests and assess regressions, coverage or acceptance evidence. Use for verification requests, excluding editorial tasks and remote database execution."
---

# gjn-qa-verification

Map acceptance criteria to existing tests and high-risk gaps. Cover positive, negative and boundary cases, plus error handling, concurrency and artifact or migration integrity where relevant. Check the build configuration and [documented commands](../../../README.md). For an applicable full offline build run `.\mvnw.cmd clean verify -o`. Use the documented SQLite importer regression when importer behavior is relevant. For documentation-only work use targeted checks.

Preserve existing tests and coverage exclusions. Keep the original failed run, diagnose it and scope any rerun. Record commands and distinguish passes, assertion failures, infrastructure errors, skips and unexecuted scenarios. Review consequential uncovered branches rather than targeting a percentage. Remote execution has its own approval and isolation requirements in [repository policy](../../../AGENTS.md).

Finish with a criterion-to-evidence map and remaining verification gaps.

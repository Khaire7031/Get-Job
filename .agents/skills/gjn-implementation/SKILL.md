---
name: gjn-implementation
description: "Plan technical execution or implement an approved Get Job Now feature, fix, refactor, API or model change. Use when product scope is agreed. Exclude product requirements definition and read-only explanations of current behavior."
---

# gjn-implementation

Read the milestone and inspect the current diff, entry points and tests. Use existing validation, authorization and error conventions. Compare alternatives only where tradeoffs affect correctness or maintenance. Prefer the smallest compatible change and consider interrupted operations, transactions and versioned writes when relevant.

For an execution plan, return affected entry points, compatibility and verification steps without editing files. When implementation is requested, use additive migrations where authorized. Published migrations are immutable under [repository policy](../../../AGENTS.md). Update affected tests and authoritative documentation. Inspect the final diff for scope and verify the normal entry points using applicable local checks. Leave publication to its separately approved workflow.

Deliver the changed-file summary, consequential design decisions, verified behavior and remaining limits. Use the [repository overview](../../../README.md) and relevant architecture, such as [job ingestion](../../../docs/03-design/job-ingestion-architecture.md).

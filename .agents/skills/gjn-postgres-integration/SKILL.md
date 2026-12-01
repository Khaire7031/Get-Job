---
name: gjn-postgres-integration
description: "Plan Get Job Now PostgreSQL migration, transaction, concurrency or benchmark checks, or execute them with current-task approval. Leave local mocked tests to offline QA."
---

# gjn-postgres-integration

Start with [repository policy](../../../AGENTS.md), the [isolation plan](../../../docs/testing/authentication-integration-test-plan.md) and [launcher](../../../tools/auth-integration/Invoke-NeonAuthIntegration.ps1). Determine approved scope before any remote operation. Use the existing authoritative target and policy rather than copying target parameters. Missing approval limits the work to planning.

For approved execution, require authenticated project mapping, exact branch, pinned direct endpoint, excluded development and production targets, expected database and both current and session roles, JDBC verify-full certificate and hostname checks, and the independent private marker. Stop on any mandatory mismatch. The backend TLS diagnostic exception applies only to the exact documented Neon target. Keep credentials and marker values private.

Execute approved scenarios with their intended migration targets. Preserve original outcomes, classify failures and use focused reruns after diagnosis. After execution verify generated schema cleanup and final inventory, clear process-local credentials, and preserve branch, marker and .env. End with approval and isolation status, scenario counts, failure history, cleanup and gaps.

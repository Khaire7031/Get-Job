# Job management PostgreSQL integration test plan

The new cases use the same gated AuthPostgresIT harness, generated schema, disposable Neon checks and private marker as the 24 existing scenarios. The existing fresh and V1 upgrade test now expects V9. The historical V5 to V6 and V7/V8 checks remain pinned to their original targets.

| Scenario | Evidence to collect after owner approval |
| --- | --- |
| Fresh migration and populated V1 upgrade | V9 applies, the catalog confirms a non-null bigint version with a default, job URL uniqueness remains validated, and Hibernate accepts the mapping |
| Populated V8 upgrade | Existing UUID, unknown status, private email, skills text and timestamp remain intact and version is zero |
| Concurrent duplicate creation and replacement | Exactly one write succeeds per URL and a competing write receives duplicate_job without partial changes |
| Concurrent replacement, status changes and edit-versus-archive | One version wins each race and the stale writer receives stale_job. Archival and preserved fields are verified on a fresh database read |
| Transaction rollback | An outer rollback undoes a flushed replacement and archive, including timestamp and version changes |
| Public and administrative data separation | The existing PostgreSQL case keeps private fields intact; offline MVC cases verify list and detail share the projection |

Compile through the ordinary offline Maven verification. Run only with owner authorization and the existing [PostgreSQL integration isolation procedure](authentication-integration-test-plan.md). The Test launcher verifies the target with read-only JDBC before running the named suite and checks the schema inventory afterward. Use mocked delivery. Record each run, retries and observed cleanup in the [milestone evidence](../codex-evidence/GJN-JOB-001.md).

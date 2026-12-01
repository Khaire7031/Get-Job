# Job ingestion integration and measurement plan

This plan extends the existing isolated PostgreSQL suite. Follow the established Neon preflight, schema isolation, private marker, launcher and postflight requirements. Owner approval is required before an integration run. Preserve all existing scenarios and use synthetic records. Do not use email delivery or request external source URLs.

## Prepared PostgreSQL scenarios

| Scenario | Assertions |
| --- | --- |
| Existing fresh and populated V1 migration case | V1 through V10 apply, older job survives, URL constraint and version definition persist |
| Existing V8-to-V9 case | Historical target stays pinned to V9 and existing authentication and job rows remain intact |
| populatedV9UpgradePreservesVersionAndKeepsSourceContentPrivate | V10 is the single new migration, populated job and user remain intact, nonzero version survives and all reviewed fields start null |
| partialImportCommitsDraftsAroundARejectedDatabaseRow | Preview leaves no records, one SQL check failure rolls back independently, surrounding rows commit as version-zero drafts and retry detects stored URLs |
| concurrentImportsAndSingleCreationShareDatabaseUniqueness | Competing batch operations and a batch versus single create each persist one exact URL |
| reviewedContentCommitsWithVersionAndReplacementRevokesApproval | Concurrent approvals resolve through the version lock, recorded review becomes visible only after activation, replacement clears approval and raw source stays separate |
| reviewRacesWithReplacementPublicationAndArchivalAndRollsBackOnConflict | Review races have a single version winner, duplicate replacement preserves the old review, rejected approval rolls back, and archive prevents later review |

HTTP authorization, protected metadata and public privacy checks run in the offline suite. The regular Maven build compiles the integration class and excludes it from test execution. The separate integration profile and launcher are reserved for the approved run.

## Performance

Generate the inputs with the fixture command in the API tests README. On an approved target, use a fresh isolated data set per sample, or apply a deterministic run suffix to every exact source URL consistently. Keep a distinct warmed-up sample and preserve the input, counts and environment details. Use the same records for preview and execution. Run several samples of each size and record median and range separately for each endpoint. Record end-to-end latency with a local client. Measure validation-only time and database statement counts using temporary local instrumentation without bind values or request logging. Record rejected, duplicate and accepted counts from the JSON. On an unseeded target, the files yield the following theoretical counts.

| Rows | Accepted | Invalid | In-batch duplicates |
| --- | --- | --- | --- |
| 1 | 1 | 0 | 0 |
| 10 | 7 | 1 | 2 |
| 50 | 35 | 5 | 10 |
| 100 | 70 | 10 | 20 |

The batch URL lookup is one query when valid non-null URLs exist. Each execution candidate incurs its own transaction, and URL-bearing candidates also receive the existing create-time existence query. Confirm actual statements and transaction costs on the approved target. There were no database latency measurements in the offline implementation.

## Administrator productivity comparison

Use equivalent synthetic jobs with stable quality criteria and compare the same operator's individual entry and batch workflows. Counterbalance order across participants or rounds. Record source preparation, individual entry or batch preparation and submission, error correction, editorial privacy review and explicit publication separately. Stop timing when the same set of eligible jobs is published and verified. Record corrections and accepted counts, total time and operator observations. The expected benefit is fewer repetitive entry actions. No productivity improvement has been measured.

## Demonstration sequence and screenshot list

1. Run the mixed preview fixture and capture the row feedback and summary.
2. Compare administrator listings or isolated URL counts before and after preview to demonstrate zero writes.
3. Execute the same batch and capture the created UUID, invalid and duplicate outcomes.
4. Open the new record in administrator detail and capture its DRAFT status and ETag. Capture its public 404.
5. Submit a public review using the current If-Match. Capture the new ETag and try a stale review to show 412.
6. Explicitly publish using the new ETag. Capture public detail with approved fields and verify the synthetic recruiter address is absent.
7. Retry the batch and show the existing duplicate. Display actual sanitized Maven and SQLite verification totals.

Use synthetic data and redact bearer headers, private configuration and database access details. Capture screenshots manually during an approved demonstration. Use mocked delivery throughout.

## Owner review benchmark and worksheet

Generate the existing synthetic fixtures first. Run the isolation launcher with -Mode Benchmark and the same locally installed Neon CLI and cached PostgreSQL driver. This selects the tagged benchmark independently of the integration suite. The benchmark uses an isolated generated schema, warms up one small batch, then runs two sequential trials per size. Each sample uses fresh URL prefixes and the same input for preview and import. It checks committed DRAFT counts directly. The Hibernate prepared statement counts cover the service calls and exclude the verification SELECT and transaction protocol traffic. Timings start after fixture parsing and exclude application setup and the pooled connection probe. The launcher preflight opens the endpoint first, so cold-start latency is outside these observations.

For the manual comparison, map approximately 10 equivalent synthetic jobs to separate source prefixes in the two workflows. For the individual workflow, supply DRAFT when creating each job. For the bulk workflow, preview, correct flagged rows and import. Review public content using the latest ETag and explicitly publish the same number of eligible jobs in both workflows. Alternate workflow order across trials. Leave measured cells blank until the operator performs the experiment.

| Trial and workflow | Order | Prepared rows | Published rows | Data preparation | API or UI interaction | Validation and corrections | Human content review | Total elapsed | Observations |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Individual | | | | | | | | | |
| Bulk | | | | | | | | | |

For the demonstration, also replace the published job using ordinary replacement and the current ETag. Capture public detail before and after to show that the reviewed fields were cleared. Keep raw private material out of the screenshots.

## Observed disposable Neon benchmark

Both sequential trials passed. The figures below are the minimum and maximum of two observations per size. Counts matched in both trials.

| Rows | Preview ms | Import ms | Accepted and committed | Invalid | Duplicate | Preview / import prepared statements |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | 257-263 | 1,035-1,157 | 1 | 0 | 0 | 1 / 3 |
| 10 | 262-302 | 5,707-7,453 | 7 | 1 | 2 | 1 / 15 |
| 50 | 269-292 | 27,447-27,809 | 35 | 5 | 10 | 1 / 71 |
| 100 | 274-295 | 56,659-56,976 | 70 | 10 | 20 | 1 / 141 |

Fixture and application context setup took 79,102 ms, including 3,564 ms for the control pool and 2,745 ms for the application pool. The pooled connectivity probe took 524 ms. The marker preflight and warmup preceded the timed batches. Cold-start latency was outside the timed measurements. Counts reflect one query for existing URLs and two prepared statements per accepted import row. Database transaction and network costs are included in service elapsed time. JSON parsing, HTTP authorization and network transport to the API client are outside the measured service calls.

These are observations on the approved remote disposable PostgreSQL target, with synthetic data and no concurrent load. They are separate from production performance and human productivity. The benchmark method took 193.625 seconds, and final read-only inventory returned zero generated schemas. An administrator interface should make progress clear while an import call is in flight and require a deliberate retry for ambiguous responses.

# Job ingestion architecture

Administrators currently retype hiring posts one at a time. Batch ingestion collects corrections in one response, detects exact duplicate source URLs and creates private drafts. Candidates get reviewed descriptions and application instructions after an explicit publication decision. Recruiters retain the privacy protections of the existing public projection.

```mermaid
sequenceDiagram
    actor Admin
    participant API as Admin API
    participant Ingest as Shared ingestion service
    participant DB as PostgreSQL
    Admin->>API: Preview structured jobs
    API->>Ingest: Validate rows and resolve exact URLs
    Ingest->>DB: Select matching source URLs
    Ingest-->>Admin: Advisory row outcomes
    Admin->>API: Execute import
    API->>Ingest: Repeat validation and duplicate checks
    loop Each accepted row
        Ingest->>DB: Commit independent DRAFT transaction
    end
    Ingest-->>Admin: Committed IDs and row outcomes
    Admin->>API: Approve public content with If-Match
    Admin->>API: Explicitly activate eligible job with current If-Match
```

The bearer security chain resolves the current account and session before reaching the controllers. The HTTP boundary limits the raw JSON body to 2 MiB even when the length is unknown and verifies the envelope. The ingestion service enforces a configurable limit of 1 to 100 rows, uses the existing create DTO and Jakarta validation, and applies shared contact and ISO date checks. An invalid row never claims its URL. Intake does not require fields the source lacks. The response caps field errors at 12 per row and avoids echoing submitted values.

Preview and execution share a single bounded lookup of existing non-null URLs. Normal creation repeats the existence check within the row transaction. The existing PostgreSQL unique constraint resolves races between import and individual create or replacement. The shared create service supplies identifiers, timestamps, initial version and the server-controlled DRAFT status. Each row runs inside a REQUIRES_NEW transaction through TransactionTemplate. Creation joins that transaction through its Spring proxy. The response marks a row CREATED after commit. Constraint-rejected rows roll back independently. An unexpected infrastructure failure stops processing and returns a request-level error. Earlier committed rows stay committed.

An atomic whole-batch transaction would discard valid work after an independent failure. Savepoints would require explicit recovery from Hibernate persistence-context failures. Independent transactions support partial success at the cost of per-row database round trips. A bounded synchronous request leaves timing and load to be measured on the approved integration target.

Request-level idempotency was considered. A durable scoped receipt would need a deterministic fingerprint, concurrent ownership, committed row receipts and crash recovery for partially committed batches. Those concerns merit a focused follow-up, especially for null-URL records. The initial workflow uses exact database uniqueness and returns current outcomes on retry.

The review endpoint writes a separate candidate-facing representation with the existing version lock. Ordinary replacement clears reviewed content, even on an identical replacement, to require a new review for the new source revision. Status transitions preserve reviewed content and existing eligibility. Public detail applies review privacy checks before projection while public summaries retain their compact shape. Review and the existing publish transition remain separate actions.

Future extraction can pass structured rows to JobIngestionService through the same intake contract. An administrator reviews the results and submits the import. Treat model output as untrusted. Extraction has no authority to create drafts outside this pipeline, approve public content, publish jobs or initiate external operations. A future administrator UI should display per-row outcomes, show private and reviewed fields separately, refresh ETags after every mutation, and collect complete, reviewed application information before offering publication.

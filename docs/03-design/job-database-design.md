# Job database design

V1 defines 39 columns in job_posts. The primary key is UUID. The two timestamps are nullable timestamp(6) without time zone. All remaining columns are nullable text. key_skills, hashtags and additional_contacts contain JSON serialized as text. application_deadline is historical text. Status has no database constraint. A read-only aggregate of the local SQLite file found one ACTIVE job. Stored PostgreSQL statuses require separate authorized verification.

| Group | Columns |
| --- | --- |
| Source | source_platform, post_url, original_post_text, post_image_url, posted_by_name, posted_by_linkedin, posted_by_designation, posted_by_image_url, posted_date_text, visibility |
| Company | company_name, company_linkedin_url, company_website |
| Role | job_title, location, work_mode, employment_type, experience, salary, domain, project, job_description, key_skills, hashtags |
| Recruiter | hr_name, hr_first_name, hr_last_name, hr_designation, hr_linkedin_url, hr_email, additional_contacts |
| Application | application_email, application_url, application_instructions, application_deadline |
| System | id, status, created_at, updated_at |

V9 adds version bigint NOT NULL DEFAULT 0. Existing UUIDs, status text, timestamps, contacts and other data are retained. Unknown legacy statuses have no automatic rewrite. The API uses JPA optimistic locking and a strong numeric ETag. It checks If-Match after loading the row and catches optimistic-lock failures when flushing. Content, lifecycle state, timestamp and version commit together. Non-idempotent mutations advance updated_at at microsecond precision.

The named uq_job_posts_post_url constraint remains authoritative for concurrent inserts and updates. Creation keeps its existing fast precheck. Replacement can retain its own URL because uniqueness excludes the row being updated. PostgreSQL allows multiple nulls. Exact submitted values are stored and compared. Tracking parameters, case, redirects, short links and equivalent LinkedIn URL spellings can produce distinct values. No canonicalization, database backfill or status constraint is introduced.

## GJN-JOB-002 reviewed content

V10 adds nullable TEXT columns public_job_description, public_application_instructions, public_application_url and public_company_url. There is no default, backfill, extra index or retention store. Existing rows keep their UUID, status, timestamps, version, contact and source fields. Their reviewed fields begin null. Published V1 through V9 remain the historical migrations. The existing unique constraint still protects exact non-null post_url values.

Review writes share the existing optimistic lock and update timestamp. An ordinary job replacement clears reviewed fields in the same transaction. Approval lives until replacement or an explicit new review. Archived jobs retain historical data. The API validates content before writing and on public detail reads. The database columns have the same TEXT storage type as existing source fields.

For an application rollback, the previous build can ignore the additive columns. Coordinate Flyway schema history validation with the owner before running an older application against the migrated schema. Preserve the reviewed data when possible. Treat removal of the columns as a separately planned destructive migration with a verified backup.

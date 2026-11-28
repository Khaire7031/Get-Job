# GJN-VAL-001 Professional email and secure application uploads

## Assessment and approval

The previous sender constructed address headers by concatenating request and stored job values. It accepted JSON without form validation, rendered a single HTML part with duplicate signatures and a remote graphic, and relied on an optional resume link. The existing Gmail client factory supported isolated testing. The Phase 1 assessment cross-checked the header injection finding in [GJN-TEST-001](GJN-TEST-001.md). The owner reported successful Gmail delivery of the previous implementation. That delivery predates this milestone.

The owner approved multipart-only submission with mandatory consent and a PDF, structured MIME using Jakarta Mail, strict PDFBox parsing, a classpath template, the original JPEG, appropriately licensed or original icon artwork, neutral attribution for existing jobs, ProblemDetail errors, and offline verification. Gmail HTTPS, OAuth Testing mode, the existing scope, PostgreSQL, and the 39-field successful job contract were retained. No schema changes were made.

## API and validation

`POST /email/send` consumes multipart with one `application` part of type `application/json` and one `resume` file part of type `application/pdf`. The application requires a canonical UUID, name of at most 120 characters, one email mailbox, an international-format phone with 7–15 digits, and the JSON boolean `replySharingConsent: true`. The existing LinkedIn, GitHub, LeetCode, HackerRank, and GeeksforGeeks field names remain optional. The accepted profile URLs are absolute HTTP(S), at most 2,048 characters, with a host and without userinfo or literal control characters. Duplicate or extra parts, unknown JSON properties, non-boolean consent, and unconsented requests are rejected. JSON-only sending and `resumeLink` are retired. Success remains plain-text HTTP 200 with `Application email sent successfully!`.

Job creation requires a nonblank title and company, each limited to 240 characters and checked for unsafe controls. Optional source and contact URLs and mailboxes, including nested contacts, are checked before the service call. The source URL is capped at 2,048 characters. The mailer revalidates stored job title, company, and recruiter mailbox. Unsafe optional listing links and unusable greeting data are omitted or replaced by the generic greeting. The job API continues to return its original successful response fields.

| HTTP status | Meaning |
| --- | --- |
| 400 | Invalid fields, malformed JSON or UUID, missing or extra parts, missing or false consent, empty PDF, corrupt PDF or encrypted PDF |
| 404 | Unknown job UUID |
| 409 | Duplicate job post |
| 413 | File or total request exceeds the configured limit |
| 415 | Unsupported request or part media type, or file bytes without a PDF signature |
| 422 | Stored job has unusable title, company, or recruiter mailbox |
| 502 | Gmail or OAuth upstream could not confirm delivery |
| 503 | Required local sender, contact, or OAuth configuration is unavailable |
| 500 | Unexpected application failure |

Errors use `application/problem+json` with a stable `code`. Bean Validation field errors carry field names and safe messages. The advice returns no raw exception or provider payload. Application logs report exception types for operational failures and the MVC log categories that can expose deserialized or rejected values are configured at INFO.

## MIME, presentation, and consent

```text
multipart/mixed
  multipart/alternative
    text/plain; charset=UTF-8
    multipart/related; type="text/html"
      text/html; charset=UTF-8
      image/jpeg inline logo
      image/png inline profile and footer icons
  application/pdf attachment
```

The service uses strict structured mailboxes and checks header-related values for controls. It serializes the Jakarta Mail message and Base64 URL-safe encodes the bytes for Gmail `users.messages.send`. Gmail OAuth credentials are initialized through the existing mockable factory. HTTP request retries are disabled for the mail delivery client.

The configured Gmail mailbox is From, with the applicant’s name in the display name. To comes only from stored `hrEmail`. CC includes the candidate when distinct from the recruiter. Reply-To lists the candidate first and the platform mailbox second, independently deduplicated. There is no BCC. The renderer uses the explicit recruiter first name when usable, a narrow white email layout with navy accents, five conditional profile links, one candidate signature, a grey recruiter note, and a compact footer. The note links to the validated original listing with neutral language because the schema does not establish where the recruiter mailbox came from. The plain-text alternative includes profile, listing, and branding links.

Candidates must make an affirmative choice after seeing this disclosure.

> I understand that this application is sent through Get Job Now and that recruiter replies may also be received by Get Job Now for application-related communication.

Replies can include confidential information. Compatible clients may populate both Reply-To mailboxes. Recipients can edit the addresses. Verify Reply and Reply All separately during controlled acceptance.

## Resume handling

The servlet allows files up to 5,242,880 bytes and requests up to 6,291,456 bytes. Tomcat can drain a bounded rejected body to return 413. The application caps the stream read independently of the reported size and checks the declared type, PDF header, and final startxref and EOF markers. PDFBox parses in strict mode with an 8 MiB memory-only stream cache, followed by a 10,000-entry cross-reference limit and a 1–500 page count check. These checks cover the inspected structure. Some PDF objects are loaded lazily and the cache limit is specific to the stream cache. Total parser CPU and heap are not sandboxed. The code does not render, execute, dereference external references, or scan embedded content for malware.

The original validated PDF bytes are attached with an ASCII filename derived from the applicant’s name, or `Candidate_Resume.pdf` when transliteration and filtering leave no usable stem. The upload filename is never used. Servlet multipart temporary data follows servlet cleanup, and the app does not retain a resume copy.

## Assets and dependencies

- **Logo** — Owner-supplied [Get Job Now Logo.jpg](../../src/main/resources/photos/Get%20Job%20Now%20Logo.jpg), unchanged 1080 × 1080 JPEG, 93,694 bytes. The logo links to the configured destination, initially the owner’s Instagram.
- **Icons** — Nine original project-created PNG badges in `photos/icons/`. They use short labels for LinkedIn, GitHub, LeetCode, HackerRank, GeeksforGeeks, Instagram, YouTube, WhatsApp, and contact. There are no third-party graphics, asset source URLs, or third-party attribution requirements. The badges are 52 px assets displayed at 26 px. Accessible text links stay visible, including when optional images are unavailable.
- **Dependencies** — Spring Boot-managed `org.eclipse.angus:jakarta.mail` and `org.apache.pdfbox:pdfbox:3.0.8`. The implementation uses Jakarta Mail for MIME construction and parsing only. Jakarta Bean Validation was already in the project. Upstream references reviewed include [Spring Boot dependency coordinates](https://docs.spring.io/spring-boot/appendix/dependency-versions/coordinates.html), [Eclipse Angus releases](https://github.com/eclipse-ee4j/angus-mail/releases), and [PDFBox security advisories](https://pdfbox.apache.org/security.html).

## Changed files

| Area | Files |
| --- | --- |
| New production Java | `ApiFailure`, `ApiExceptionHandler`, `EmailInput`, `MimeMessageBuilder`, `ResumeValidator` |
| Updated production Java | `EmailController`, `JobPostController`, `EmailRequestDTO`, `JobPostRequestDTO`, `EmailService`, `EmailTemplate`, `JobPostService` |
| Build and resources | `pom.xml`, `application.properties`, new `templates/application-email.html` and nine PNGs, existing owner logo preserved |
| Tests | Updated email and job controller, template, and service tests. Added `EmailUploadLimitTest` and `ResumeValidatorTest`. |
| Fixtures and documentation | `README.md`, `api-tests/README.md`, email send and negative examples, job create and negative examples, this report, the preview, `synthetic-resume.pdf`, and its binary Git attribute |

The working copies of the two previously staged REST Client fixtures now use the approved contract and fictional data. The pre-existing staged versions were left in the index.

## Offline preview and live acceptance

Open [application-email-preview.html](../previews/application-email-preview.html). It was generated by the production renderer with fictional candidate and listing details, replacing CID URLs with local paths. It does not depend on an application instance or send a message. The browser preview cannot verify Gmail or Outlook rendering.

After separate owner approval:

1. Create a fictional development job addressed to a tester-controlled recruiter inbox. Use a tester-controlled candidate inbox, the synthetic PDF, and explicit consent.
2. Submit the multipart example and check HTTP 200, the recruiter inbox, candidate CC, and sender display name.
3. Check the layout, profile links, logo and logo link, original listing link, recruiter note, footer links, and a single signature.
4. Open the PDF and verify the attachment name and contents.
5. Check Reply recipients and verify delivery of a controlled reply to both the candidate and platform. Check Reply All separately.
6. Review mobile Gmail, clients that block images, and plain-text presentation.

Keep the endpoint private until authentication, authorization, rate limits, abuse prevention, and privacy controls are implemented. Live email, reply tests, and Git publication are separate approval checkpoints.

## Suggested commit sequence

1. `feat(email): require consent and validate multipart applications` with the MIME, PDF, renderer, configuration, assets, and test changes that make the replacement endpoint buildable together.
2. `docs(email): add multipart fixtures, preview, and verification evidence` with the synthetic PDF test fixture included in the first commit because the tests read it.


## Offline verification results

- Maven Wrapper 3.10.1 completed `clean verify -o -Dgjn.generatePreview=true` in **45.888 s**. Surefire recorded **109 tests, zero failures, zero errors, and zero skips**. The installed runtime was Eclipse Temurin **25.0.4.1+1**. Maven compiled with release 17 and the packaged application class inspected had major version 61. Java 17 runtime execution was outside this verification.
- The standalone importer passed all **20 checks**, including six transaction and lock, seven snapshot, and seven destination cases. It ran under a process-only PowerShell script execution-policy override.
- The loopback embedded servlet accepted a file at 5 MiB, rejected a file one byte over 5 MiB, and rejected a complete multipart body above 6 MiB even though its individual files fit. The email service remained mocked in that test. Gmail MIME tests captured and parsed the outbound Gmail message using the existing factory seam. They verified the sender and complete recipient list, no BCC, the subject, the MIME nesting, plain and HTML content, matching unique inline CIDs, and the exact PDF bytes and filename.
- Tests covered invalid and injected mailboxes, consent and JSON type handling, unsafe URLs, escaping, legacy job validation, unavailable assets, and upstream failure without an application retry. The PDF tests covered type and size, truncated and malformed content, encrypted documents including empty user passwords, and excessive page count. The default suite used mocks and a loopback servlet context with no database auto-configuration. No live Gmail, OAuth, or Neon calls were made.
- JAR inspection verified the original JPEG by SHA-256 comparison with the source asset, the nine icons, and the HTML template. A Java classloader loaded the resources directly from the packaged JAR and decoded all ten images. The JAR excluded .env files, HTTP fixtures, the synthetic PDF, preview, test classes, and coverage artifacts. Packaged datasource and OAuth properties contained placeholders. The local credential-pattern scan found zero matches in the reviewed Java, configuration, fixture, and preview files. This was a focused source and artifact scan plus advisory review for the introduced dependencies. A whole-repository dependency scanner was outside the offline checks.
- The preview referenced ten working local image paths and contained one candidate sign-off. Remaining live checks include delivery, reply behavior, and rendering in Gmail and Outlook.

### JaCoCo

Both HTML and XML reports were generated under `target/site/jacoco/`.

| Scope | Line | Branch |
| --- | ---: | ---: |
| Overall | 443/461 (96.10%) | 219/242 (90.50%) |
| Services combined | 311/323 (96.28%) | 132/146 (90.41%) |
| Email service package | 247/259 (95.37%) | 124/136 (91.18%) |
| Job service package | 64/64 (100%) | 8/10 (80.00%) |
| Controllers and advice | 57/57 (100%) | 31/34 (91.18%) |
| DTOs | 24/24 (100%) | 31/34 (91.18%) |
| Configuration | 49/50 (98.00%) | 25/28 (89.29%) |
| Application entry point | 1/6 (16.67%) | None counted |
| Entity | 1/1 (100%) | None counted |
| Repository interface | None counted | None counted |

Uncovered lines include the real Gmail factory and OAuth refresh, application startup, and defensive branches. Remaining branch gaps include DTO null handling, multipart and HTTP error variants, a database constraint distinction, malformed optional rendering inputs, PDF metadata bounds, and production environment guards. The reports include the specific missed counters without new coverage exclusions.

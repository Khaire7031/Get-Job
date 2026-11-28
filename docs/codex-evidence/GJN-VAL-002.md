# GJN-VAL-002 Professional application email

## Design and behavior

The owner reviewed a GJN-VAL-001 email in Gmail and found its candidate card, decorative border, branded signature, and stacked footer too similar to an automated form or newsletter. The revised email uses a white background, left-aligned 14 px body text, and natural spacing. A validated recruiter first name or “Dear Hiring Team” opens the application. The opening uses the stored title and company, with a usable location when the same location does not already appear in the title or company. It is followed by the optional introduction, an attachment sentence and invitation to consider the applicant for future relevant opportunities, optional profile links, and a single thank-you.

The signature shows the candidate's name, linked phone, and linked email once. A compact grey strip contains the original validated post URL, reply-addressing disclosure, and support link. The linked logo appears only in the secondary platform footer, followed by one tagline and the social links. Plain text carries the same facts, disclosures, and usable profile URLs.

## Multipart API and introduction

`POST /email/send` takes an `application/json` part named `application` and an `application/pdf` part named `resume`. The application still requires `jobId`, `candidateName`, `candidateEmail`, `phone`, and explicit boolean `replySharingConsent: true`. The five profile URL fields remain optional. The original multipart payload continues to work and returns the same plain-text HTTP 200. PDF validation and the 5 MiB file and 6 MiB request limits remain in force. Invalid requests use the existing ProblemDetail contract.

| Optional field | Limit |
| --- | --- |
| `education`, `institution` | 150 characters each |
| `experienceSummary` | 500 characters |
| `skills` | 12 nonblank strings of up to 60 characters each |
| `certifications` | Five nonblank strings of up to 150 characters each |

Missing or null fields, blank scalar values, and empty lists omit the relevant sentence. Bean Validation rejects excessive sizes and unsafe controls, including line breaks and directional overrides. JSON arrays require actual text entries. Java sentence composition trims and case-insensitively deduplicates list entries, preserves the first spelling, and joins lists with commas and a final conjunction. The experience summary uses the candidate’s own wording, with terminal punctuation supplied when absent. Use first-person experience sentences and enter only certifications held. Example output includes “My educational background includes B.Tech in Information Technology from Example Institute.” and “My skills include Java, Spring Boot, and REST APIs.” The composer adds no graduation status, inferred experience, achievements, or résumé-derived information. Candidate text is escaped in HTML and stays out of headers and attachment filenames.

## Assets, MIME, and scope

The owner supplied all nine replacement assets directly under `src/main/resources/photos/`. The loader checks their actual JPEG or PNG type, maintains their aspect ratios, and embeds only assets referenced in the email. The footer logo remains the original JPEG and uses the configured destination. Accessible text links replace missing or unreadable profile or social images. Earlier initials-based PNGs under `photos/icons/` are preserved on disk. External sources and usage terms for the owner-supplied files were not provided.

| Format | Files in `photos/` |
| --- | --- |
| PNG | `linkedin.png`, `leetcode.png`, `hackerrank.png`, `email.png` |
| JPEG | `github.jpg`, `geeksforgeeks.jpg`, `instagram.jpg`, `youtube.jpg`, `whatsapp.jpg`, `Get Job Now Logo.jpg` |

The existing Gmail factory, Gmail HTTPS transport, multipart MIME builder, structured recipient handling, header validation, Reply-To deduplication, consent, and PDF validator remain in place. This milestone adds no dependencies, OAuth scopes, database schema, or storage. [Historical GJN-VAL-001 evidence](GJN-VAL-001.md)

## Files and index

- Added `CandidateIntroduction.java`, `EmailImages.java`, `CandidateIntroductionTest.java`, the minimal preview, and this evidence.
- Updated `EmailRequestDTO.java`, `EmailTemplate.java`, the HTML template, `EmailControllerTest.java`, `EmailTemplateTest.java`, `EmailServiceTest.java`, both email REST fixtures, both READMEs, and the full preview.
- The initial index contained GJN-VAL-001 changes and a send-fixture address outside the example domain. Its working copy also contained an owner edit to that field. The pre-edit working fixture was preserved in a local temporary copy. Both new working examples use fictional details. Review the working fixture before any later publication. The index was left intact.

## Offline previews and manual acceptance

Open the [complete example](../previews/application-email-preview.html) or the [minimal example](../previews/application-email-minimal-preview.html). Both use production rendering and local image paths. Regenerate with `-Dgjn.generatePreview=true` during the offline Maven test run.

After separate live approval, create a fictional development job and use tester-controlled recruiter and candidate inboxes. Send the complete and minimal examples with a synthetic PDF and explicit consent. Verify HTTP success, the recruiter greeting, natural opening and introduction, the compact signature and footer, absence of empty sections in the minimal email, and the original listing and contact links. Open the PDF and confirm candidate CC, Reply, and Reply All behavior. Check images-disabled and mobile Gmail rendering. Browser previews do not establish Gmail or Outlook rendering behavior.

Keep the prior milestone as a coherent baseline for later publication. Suggested follow-up commits group the composer, presentation, supplied assets and regression tests together, then the fixtures, previews and evidence.

## Verified results

- Offline Maven `clean verify -o -Dgjn.generatePreview=true` passed **133 tests** with **zero failures, errors, or skips** in **51.686 seconds**. The runtime was the existing Eclipse Temurin 25.0.4.1 installation. Compilation release 17 was verified in the build and by class file major version 61 in the JAR.
- The standalone importer passed all **20 regression checks**. Neither run sent email or used Gmail, OAuth, or Neon. Existing multipart, MIME, PDF, recipient, consent, header injection, and environment scenarios ran alongside the redesign cases.
- Extracted JAR image bytes matched all ten owner originals by SHA-256. The JAR contained the classpath HTML template and excluded .env files, literal datasource and OAuth credential settings, HTTP and PDF fixtures, previews, and test classes. The HTML previews referenced ten and five decodable local images respectively.
- Staged and working-tree whitespace checks passed. The staged index fingerprint matched the pre-edit fingerprint. Earlier evidence was preserved.

| JaCoCo scope | Line | Branch |
| --- | ---: | ---: |
| Overall | 510/534 (95.51%) | 261/288 (90.62%) |
| Services combined | 364/381 (95.54%) | 166/182 (91.21%) |
| Email service package | 300/317 (94.64%) | 158/172 (91.86%) |
| Job service package | 64/64 (100%) | 8/10 (80.00%) |
| Controllers and advice | 57/57 (100%) | 31/34 (91.18%) |
| DTOs | 38/39 (97.44%) | 39/44 (88.64%) |
| Configuration | 49/50 (98.00%) | 25/28 (89.29%) |
| Application entry point | 1/6 (16.67%) | None counted |
| Entity | 1/1 (100%) | None counted |

JaCoCo XML and HTML reports are under `target/site/jacoco/`. Remaining gaps include the real Gmail factory, application startup, defensive type and resource handling, and uncommon database and configuration failures. Live mail-client acceptance remains pending.

## Final design refinements after owner review

The owner reviewed the delivered redesign in Gmail and requested small presentation refinements. The name in the UTF-8 MIME From header now contains only the candidate name. The configured authorized mailbox, candidate CC, and both Reply-To recipients retain their previous behavior.

The opening includes a blue, underlined “(Job Post)” link inline after the company and location when the stored post URL is valid. Plain text includes the usable URL. The compact recruiter note uses neutral wording, “View the original job post,” because the current schema does not establish recruiter-email provenance. It omits the source sentence when the URL is unavailable, and keeps both the blue support link and the reply-addressing disclosure.

The main body and text-only signature use 14 px Arial, Helvetica, or the client’s sans-serif fallback with 1.5 line spacing. Profile images render at 27 px high, the linked footer logo at 36 px, and the social icons in 25 px circular slots. Wide artwork keeps its original proportions inside the slot. Circular styling may fall back to square in clients with limited CSS support. Original JPEG and PNG assets remain the CID sources. The footer uses “Get Job Now” and “Find. Apply. Get Hired.” with wrapping on narrow screens.

Both [full](../previews/application-email-preview.html) and [minimal](../previews/application-email-minimal-preview.html) previews were regenerated from the production renderer with fictional data. The application body, optional introduction, multipart API, PDF validation, and transport security retain their existing behavior. Live acceptance of these final refinements requires separate approval.

### Final refinement verification

- Offline Maven `clean verify -o -Dgjn.generatePreview=true` passed **134 tests** with **zero failures, errors, or skips**. Maven reported **1 minute** using the installed Temurin 25.0.4.1 runtime. The JAR contains Java 17 bytecode.
- The standalone importer passed all **20 checks**. Automated MIME assertions verified the exact candidate-only display name and preserved the authorized sender, CC, both Reply-To recipients, CID parts, and PDF attachment.
- JaCoCo reported **95.60% overall line coverage** (521/545) and **91.18% overall branch coverage** (279/306). Services reached **95.66% line coverage** (375/392). Controllers and advice reached **100% line coverage** (57/57).
- The packaged JAR contained the classpath template and all ten owner image files, matching the sources byte for byte by SHA-256. It contained no .env, HTTP or PDF fixture, or preview paths. The full and minimal previews referenced ten and five valid local image paths, respectively.
- Staged and working-tree whitespace checks passed. The Git index fingerprint was unchanged. No live email, Gmail, OAuth, or Neon operations were run.

### Approved recruiter note wording

The recruiter note now reads “This application is facilitated by Get Job Now based on the original job post. We would be delighted to support your future recruitment needs. Get in touch.” It links “original job post” to the validated job URL and “Get in touch” to the configured support mailbox. Missing or unsafe post URLs shorten the first sentence to “This application is facilitated by Get Job Now.” The next line reads “Replies are addressed to both the applicant and Get Job Now.” The plain-text alternative mirrors the wording and includes the usable job URL and support address.

The note retains its full-width layout with a #F2F2F2 background, dark text, 11 px typography, minimal padding, and natural wrapping. Both links use #1155CC. The full and minimal previews use the production renderer and fictional details.

Offline Maven `clean verify -o -Dgjn.generatePreview=true` passed **134 tests** in **55.874 s**, with zero failures, errors, or skips. The importer passed **20 of 20 checks**. JaCoCo reported **95.60% line** and **91.18% branch** coverage. Both previews and the packaged template were verified, the ten active packaged images matched the working originals, and Git whitespace checks passed. The Git index and existing owner asset edits were preserved. Live services were outside this verification.

### Recruiter note table and refreshed owner artwork

The recruiter note uses the approved wording in a full-width presentation table. Inline background styling and a cell-level bgcolor set the background to #EEEEEE. The cell uses #222222 text, 11 px normal-weight type, and 6 px by 8 px padding. The original job post and configured support links use #1155CC. When the post URL is missing or unsafe, the first sentence omits the source reference.

The reply-sharing disclosure appears as a separate line below the note in HTML and a separate paragraph in plain text. The repository does not have a candidate-facing confirmation screen. The explicit candidate consent requirement, candidate CC, and Reply-To configuration remain in force.

Git and the working resources identified three owner updates. The renderer now uses `geeksforgeeks.png` (PNG, 447 × 447), `github.png` (PNG, 900 × 473), and `youtube.jpg` (JPEG, 1,000 × 1,000). The images are loaded directly from the classpath and embedded as the original bytes. Circular presentation uses inline styling and requires no generated derivatives. Both offline previews were refreshed from the production renderer.

Offline Maven `clean verify -o -Dgjn.generatePreview=true` passed **134 tests**, with zero failures, errors, or skips. JaCoCo reported **95.42% line** (521/546) and **90.97% branch** (282/310) coverage. Both previews were checked for the grey table and separate disclosure. SHA-256 verified that the three refreshed images in the JAR match the working originals. The replaced root-level assets were absent from the JAR. Git whitespace checks passed. The image updates became staged during verification independently of this work. The renderer, tests, previews, and evidence changes were left unstaged. Live services were outside this verification.

### Final email copy

The reply-sharing line was removed from the HTML and plain-text email bodies at the owner's request. The explicit consent requirement, candidate-facing disclosure in the application integration documentation, and MIME Reply-To behavior remain in effect.

### Layout and spacing refinement

The white rectangle came from the forced white body background combined with an 8 px outer margin and a wrapper without internal padding. The main email now inherits the client background and text color. A fluid presentation table provides 12 px vertical and 14 px horizontal cell padding around the left-aligned content. The inner wrapper caps the width at 640 px where supported. Body text uses 14 px Arial, Helvetica, or sans-serif with 1.5 line height and 13 px paragraph spacing. Profile links have individual spacing and can wrap at ordinary spaces.

The approved recruiter note text and links are unchanged. The grey table cell uses #EEEEEE via inline background color and bgcolor, #222222 text at 11 px and 1.5 line height, 8 px by 12 px internal padding, and a 5 px corner radius. Table spacer rows provide 16 px above and 12 px below the note. Clients that omit the radius can still render the grey cell and its padding. The footer inherits the client background, aligns the logo and links vertically, and allows the social links to wrap. Existing icon dimensions, signature, and email behavior are preserved.

The [full preview](../previews/application-email-preview.html) and [minimal preview](../previews/application-email-minimal-preview.html) show the production markup. Gmail and Outlook rendering still require a client check.

Offline Maven `clean verify -o -Dgjn.generatePreview=true` passed all **134 tests**, with zero failures, errors, or skips, in **49.753 seconds**. JaCoCo reported **95.43% line** (522/547) and **90.38% branch** (282/312) coverage. Both regenerated previews retained the same visible text, link destinations, and image markup as their staged baselines. Git whitespace checks passed and the index fingerprint matched. No live email or external service was used.

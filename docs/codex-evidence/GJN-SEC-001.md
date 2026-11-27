# GJN-SEC-001 — Remove hardcoded credentials

## Objective and root cause

Move Gmail OAuth configuration to runtime settings while preserving the Gmail
API and existing REST contracts. GitHub Push Protection rejected the initial
push because the project embedded Google OAuth values in Java constants and
duplicated credential values in comments in the Spring properties file.

## Assessment

- The Gmail service embedded a client ID, client secret, and refresh token.
  The Spring properties file repeated the client ID and secret in comments.
- The root `.env` was empty. A second, ignored `.env` under
  `src/main/resources` contained OAuth-related material with no recognized
  environment assignments. The first verification build included that file
  in the JAR through Maven's default resource copying.
- SQLite uses a local file and has no username or password in the application
  configuration. The targeted working-tree scan found no other known OAuth
  token, API key, or private key signatures in tracked files after the edits.
  This scan covered known patterns and cannot rule out every secret format.
- The two HTTP fixtures contained personal contact details and profile links.
  Git listed no tracked paths matching the updated ignore rules.

## Implementation

| File | Change |
| --- | --- |
| `EmailService.java` | Injects Spring configuration through the constructor and checks for blank settings before constructing a Gmail client. |
| `application.properties` | Maps the three requested environment variables and explicitly imports the optional project-root `.env`. |
| `.env.example` and `README.md` | Provide placeholder settings and Windows PowerShell, VS Code, and hosting instructions. |
| `.gitignore` | Ignores local secret, token, database, build, and log files while allowing the example file. |
| `pom.xml` and `.dockerignore` | Exclude local credential files from Maven resources and the Docker build context. Maven keeps the parent's application configuration filtering behavior. |
| `src/Create-Job-post.http` and `src/test/java/com/pdk/job/test-api.http` | Replace contact details and links with fictional examples while keeping request methods, routes, and JSON fields. |

Process environment variables take precedence over the local file. Blank OAuth
settings allow the application and non-email features to start. The service
checks them before network access when an email is requested. Gmail client
creation, message formatting, sending, and the SQLite configuration retain
their existing flow.

## Verification

The first `.\mvnw.cmd clean verify` attempt failed during wrapper bootstrap.
With the JDK bundled with the local VS Code Java extension and access to
Maven's caches and Maven Central, the wrapper compiled 11 application sources
and ran the existing context test. One test passed with zero failures, errors,
or skips. The build used dummy process environment values and in-memory
SQLite. The first JAR inspection found the ignored resource copy of `.env`,
which prompted the Maven and Docker exclusions.

After those exclusions, `.\mvnw.cmd clean verify` passed again with one test,
zero failures, zero errors, and zero skips. Opening the final JAR with
`System.IO.Compression.ZipFile` confirmed the resource `.env` was gone and
found no matching OAuth credential or token filenames. `Get-FileHash`
confirmed both local environment files and the SQLite database were unchanged.

A temporary offline probe compiled with `javac` and ran with `java` against
the extracted application classes. It checked constructor injection from
the optional `.env`, process environment precedence, and the missing-settings
guard before Gmail network access. All three cases passed with dummy data.
Sandboxed Java could not read the extracted classpath, so the successful run
used an approved local JDK invocation.

A second Java probe read the sanitized job fixture and exercised the real
HTTP endpoints on a loopback-only server with in-memory SQLite. Create
returned HTTP 201, and list and retrieve returned HTTP 200 with the created
job UUID. No email request was made.

PowerShell `ConvertFrom-Json` parsed both request bodies and a domain check
confirmed that their email addresses and body URLs use `example.com`.
`git check-ignore` confirmed the local files and representative secret, token,
SQLite, build and log paths are ignored. The example file is trackable.
`git ls-files -ci --exclude-standard` returned no paths. Filename-only
`git grep` scans distinguished the cleaned working tree from the existing
Git index, which still contains the original committed values.

An early inspection exposed old OAuth values in terminal output because its
redaction missed commented properties. Subsequent scans used filenames and
statuses only.

## Remaining risks and human review

- [ ] Revoke the old refresh token and rotate the exposed OAuth client
  secret. Store replacement values in the root `.env` or hosting environment.
- [ ] Treat older artifacts containing the resource file and the original
  Git commit as exposed. Review an approved history cleanup before attempting
  another push. No Git history was changed by this task.
- [ ] Review the working-tree changes and run the application's normal local
  startup with replacement credentials. A live Gmail send and Docker build
  are outside the executed checks.

Suggested commit message

`fix(security): load Gmail OAuth credentials from runtime configuration`

## Lessons learned

Git ignore rules protect staging. Maven and Docker need their own exclusions
for files already present in a local checkout. Inspect the packaged artifact
as part of credential cleanup and keep scan output limited to paths and
statuses.

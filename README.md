# Get Job Now

## Run locally with Neon PostgreSQL

Use JDK 17 or newer and a Neon development branch with a read-write compute.
In the Neon connection dialog, select that branch and disable connection
pooling to obtain the direct endpoint. Add these entries to the existing
project-root `.env` alongside the Gmail settings.

```properties
DB_URL=jdbc:postgresql://your-development-direct-host/your-database?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory
DB_USERNAME=replace-with-development-role
DB_PASSWORD=replace-with-development-password
```

Use the direct host and database from Neon. The example uses Java's default
certificate trust store and verifies the server hostname. Put the credentials
in their own entries. The local file uses Java properties syntax. Process
environment settings take precedence over the file.

```powershell
.\mvnw.cmd clean verify
.\mvnw.cmd spring-boot:run
```

Flyway creates the schema on startup, then Hibernate validates it. Start
against the intended development database. If it already has application
tables and no Flyway history, review that schema before starting. For production,
configure the three database variables in the hosting environment using the
production endpoint and role, and review the target before deploying a build
that applies migrations.

The first connection after compute suspension can take longer. If startup
times out, check compute status, direct-host reachability and TLS trust.
For authentication failures, confirm that the role and password belong to the
selected branch and check for process environment overrides. The SQLite data
import is a separate step. Keep the original SQLite file and its backup.

## Configure Gmail locally

Use `.env.example` as a reference for the three Google OAuth settings.
Add any missing settings to the same project-root `.env` used for PostgreSQL.
Use one unquoted `NAME=value` entry per line, without an `export` prefix.

If you previously kept credentials under `src/main/resources/.env`, enter
their replacements in the project-root `.env`. Maven excludes the resource
copy from the packaged application.

With a JDK installed and available to Maven, run this from Windows PowerShell
in the project root:

```powershell
.\mvnw.cmd spring-boot:run
```

In VS Code, open the project folder. Edit `.env` using the editor, then open an
integrated PowerShell terminal in the project root and run the same command.
If launching with the Java debugger, use the project root as the working directory.

In production, set `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, and
`GOOGLE_REFRESH_TOKEN` in the hosting platform's environment settings.
Process environment variables take precedence over entries in `.env`.
The application can start without Gmail credentials. Sending an application
email requires all three settings.

The HTTP fixtures use fictional contact information. Replace the sample job ID
with the UUID returned by the create-job request when testing against a local
database. The email request calls Gmail when valid credentials are configured.

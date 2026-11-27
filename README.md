# Get Job Now

## Configure Gmail locally

Keep the existing `.env` in the project root. If it is empty, open
`.env.example` as a reference and add the three settings to `.env`. Replace
the placeholder values in the local file with your current Google OAuth
credentials. Use one unquoted `NAME=value` entry per line, without an
`export` prefix. Spring Boot explicitly imports this optional file as Java
properties when launched from the project root.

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

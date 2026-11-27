# Manual API tests

Open this folder in VS Code and install the REST Client extension. Open an
`.http` file and select **Send Request** above the desired request. Each file
defines `@baseUrl = http://localhost:3000`. Edit that line for a different
local address. To manage the URL centrally, remove the file-level declarations
from your local copies and define `baseUrl` under the REST Client environment
settings below.

Use a local application attached to a disposable database for job creation
and duplicate checks. Keep Gmail credentials absent for negative email checks.
The successful email example requires an application with a mocked Gmail
transport. The default application has a real transport when configured.
Fictional addresses alone do not prevent delivery attempts.

| File | How to run it |
| --- | --- |
| `health/health.http` | Read-only health check. Expect plain-text 200. |
| `job-posts/create-job.http` | Creates a database record. Expect 201 and copy the returned `id`. The second request reads it back using a same-file reference and returns 200. Change the post URL for a fresh create if the example is already seeded. |
| `job-posts/get-all-jobs.http` | Read-only list. Expect a JSON array and 200. |
| `job-posts/get-job-by-id.http` | Set `jobId` to an existing disposable job UUID. Expect JSON and 200. |
| `job-posts/negative-tests.http` | Use an unseeded UUID for 404. Malformed UUID and JSON return 400. Seed the exact URL in the duplicate request first to obtain 409. The duplicate request can create a row if the URL is absent. |
| `email/send-email.http` | With a mocked transport and a disposable job that has an `hrEmail`, set `jobId` and expect 200. A configured live transport may send a real email. |
| `email/negative-tests.http` | Use an isolated app with Gmail disabled or mocked. Malformed JSON and UUID return 400. An unseeded UUID and an empty object currently return 500. |

To reuse an ID across files, copy it from the create response and add a local
VS Code settings entry. Select **REST Client: Switch Environment** and choose
`gjn-local` before sending a request that uses `{{jobId}}`. Named response
variables are used within the create file.

```json
{
  "rest-client.environmentVariables": {
    "gjn-local": {
      "baseUrl": "http://localhost:3000",
      "jobId": "00000000-0000-4000-8000-000000000001"
    }
  }
}
```

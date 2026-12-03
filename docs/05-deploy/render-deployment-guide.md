# Render Stage A deployment guide

For the owner-approved existing production database path, use this guide only after GJN-DEPLOY-BE-002-A clears the database gate. During separately approved GJN-DEPLOY-BE-002-B, explicitly set `SPRING_PROFILES_ACTIVE=production` in the service, which overrides the image default. The current Blueprint still selects staging. Use the manual dashboard path for this milestone, or obtain approval for a production-specific Blueprint change before syncing. Set only the verified production runtime database settings and use the approved release policy below. [Production database handoff](../codex-evidence/GJN-DEPLOY-BE-002-A.md)

On the authorized Windows owner account, find the exact non-secret settings in `%LOCALAPPDATA%\GetJobNow\production-render-handoff.properties`. The runtime password is encrypted for that Windows user in the adjacent `production-runtime-password.dpapi` file. Keep `PORT` managed by Render. Keep the migration credential, auth configuration and the handoff files out of Git and Render build inputs.

After deployment approval, open the intended Render service in the owner account and focus its masked `DB_PASSWORD` value field. Use a private Windows desktop with clipboard history and cross-device clipboard sync off, and a local Windows PowerShell session without transcription. Run the following block to copy the value without displaying it. Paste it directly into the masked Render field, save the secret, then run `[System.Windows.Clipboard]::Clear()` in that same PowerShell session. Keep the field masked throughout.

```powershell
Add-Type -AssemblyName PresentationCore
$path = Join-Path $env:LOCALAPPDATA 'GetJobNow\production-runtime-password.dpapi'
$encrypted = (Get-Content -Raw -LiteralPath $path).Trim()
$secret = ConvertTo-SecureString $encrypted
try {
    [System.Windows.Clipboard]::SetText([Net.NetworkCredential]::new('', $secret).Password)
} finally {
    $secret.Dispose()
}
```

The runtime role is scoped to health-only operation. Review exact table permissions before enabling functionality.

This is the procedure for GJN-DEPLOY-BE-002 after owner approval and publication. The first Blueprint sync or creation of a Git-backed web service can deploy. Review the intended commit and complete the [Neon preflight](neon-staging-and-migration-guide.md) first.

| Dashboard setting | Value |
| --- | --- |
| Service | New Web Service, name `get-job-now-backend` |
| Source | GitHub `Khaire7031/Get-Job`, branch `main` |
| Runtime and plan | Docker, Free. Stop if Free is unavailable. |
| Region | Confirm availability and select a region near the approved Neon staging endpoint. |
| Root and Dockerfile | Root Directory blank for repository root. Dockerfile `./Dockerfile`. Docker build context repository root. |
| Commands | Leave Docker Command and Pre-Deploy Command blank. |
| Health check | `/health` |
| Automatic deploys | Select **On Commit** for the existing service. The repository Blueprint declares `autoDeployTrigger: commit`. |
| Environment | Follow the [environment checklist](backend-environment-variables.md). |

Use the [Blueprint](../../render.yaml) instead of the manual flow, if desired. Review the preview for one Free Docker web service and no Render database or paid resources. The three `sync: false` values are supplied via setup or the service's Environment page. Use the assigned HTTPS URL from the dashboard. Confirm branch, linked commit, runtime, plan and auto-deploy settings after creation. The root and build context use Render's repository-root defaults. `render blueprints validate render.yaml` is the owner-side, workspace-aware validation, subject to approved CLI access. [Blueprint reference](https://render.com/docs/blueprint-spec) · [Render CLI](https://render.com/docs/cli-reference)

Render expects `0.0.0.0:$PORT` and normally injects `10000`. Spring falls back to 3000 locally. The Dockerfile's EXPOSE is image metadata. Render routes to the live port. The runtime is an Ubuntu Temurin 17 JRE, uses UID/GID 10001, and writes temporary files to standard `/tmp`. Java runs as the container process and receives SIGTERM. Spring allows 15 seconds per shutdown phase. Render describes a default 30-second total termination window, so verify actual drain and exit. The wrapper pins Maven's version. Base image tags track Java 17 patches, so record tested image digests where reproducibility matters. The build copies only the main tree and build metadata. [Port binding](https://render.com/docs/web-services) · [Render deploy lifecycle](https://render.com/docs/deploys)

## Free-tier limits to plan around

Render documents 512 MB and 0.1 CPU, 15 minutes to idle spin-down, about a minute to resume and 750 shared workspace hours per calendar month. Build minutes and outbound bandwidth count against workspace allowances. Free instances have an ephemeral filesystem, no persistent disks, interactive shell or one-off jobs, and cannot receive private-network traffic. The paid pre-deploy command is outside this setup. Use no persistent filesystem storage for candidate data, resumes or credentials. Confirm quota and pricing settings before the owner creates a service. [Free limitations](https://render.com/docs/free) · [Compute plans](https://render.com/docs/blueprint-spec)

Render documents a 120-minute build and 15-minute start-command budget, separate from health and port detection. Render advertises HTTP request handling up to 100 minutes. Application and proxy deadlines should be much lower. Vercel external rewrites allow up to 120 seconds, which a cold startup plus Neon wakeup can approach. Verify timing on the actual plan. [Render deploys](https://render.com/docs/deploys) · [Render HTTP timeouts](https://render.com/docs/render-vs-heroku-comparison) · [Vercel limits](https://vercel.com/docs/limits)

Backend CI runs independently on every push to `main` and on pull requests. Render **On Commit** can start a deployment as soon as `main` changes, before CI finishes. In the existing service's Settings, the owner can select **On Commit** under Auto-Deploy. The repository Blueprint selects staging and should not be synced to production. [Render deployment modes](https://render.com/docs/deploys#configuring-auto-deploys)

After each approved push, verify Actions and the Render deployment or skip event, record the actual running SHA, and check HTTPS GET and HEAD health and the health-only restrictions. Investigate failed deployments. Record unavailable provider evidence as outstanding verification.

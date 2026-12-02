# Render Stage A deployment guide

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
| Automatic deploys | Off. Select Off before creation where available and verify the effective setting immediately. Prefer the Blueprint with explicit Off. |
| Environment | Follow the [environment checklist](backend-environment-variables.md). |

Use the [Blueprint](../../render.yaml) instead of the manual flow, if desired. Review the preview for one Free Docker web service and no Render database or paid resources. The three `sync: false` values are supplied via setup or the service's Environment page. Use the assigned HTTPS URL from the dashboard. Confirm branch, linked commit, runtime, plan and auto-deploy settings after creation. The root and build context use Render's repository-root defaults. `render blueprints validate render.yaml` is the owner-side, workspace-aware validation, subject to approved CLI access. [Blueprint reference](https://render.com/docs/blueprint-spec) · [Render CLI](https://render.com/docs/cli-reference)

Render expects `0.0.0.0:$PORT` and normally injects `10000`. Spring falls back to 3000 locally. The Dockerfile's EXPOSE is image metadata. Render routes to the live port. The runtime is an Ubuntu Temurin 17 JRE, uses UID/GID 10001, and writes temporary files to standard `/tmp`. Java runs as the container process and receives SIGTERM. Spring allows 15 seconds per shutdown phase. Render describes a default 30-second total termination window, so verify actual drain and exit. The wrapper pins Maven's version. Base image tags track Java 17 patches, so record tested image digests where reproducibility matters. The build copies only the main tree and build metadata. [Port binding](https://render.com/docs/web-services) · [Render deploy lifecycle](https://render.com/docs/deploys)

## Free-tier limits to plan around

Render documents 512 MB and 0.1 CPU, 15 minutes to idle spin-down, about a minute to resume and 750 shared workspace hours per calendar month. Build minutes and outbound bandwidth count against workspace allowances. Free instances have an ephemeral filesystem, no persistent disks, interactive shell or one-off jobs, and cannot receive private-network traffic. The paid pre-deploy command is outside this setup. Use no persistent filesystem storage for candidate data, resumes or credentials. Confirm quota and pricing settings before the owner creates a service. [Free limitations](https://render.com/docs/free) · [Compute plans](https://render.com/docs/blueprint-spec)

Render documents a 120-minute build and 15-minute start-command budget, separate from health and port detection. Render advertises HTTP request handling up to 100 minutes. Application and proxy deadlines should be much lower. Vercel external rewrites allow up to 120 seconds, which a cold startup plus Neon wakeup can approach. Verify timing on the actual plan. [Render deploys](https://render.com/docs/deploys) · [Render HTTP timeouts](https://render.com/docs/render-vs-heroku-comparison) · [Vercel limits](https://vercel.com/docs/limits)

After publishing, check GitHub Actions on the approved commit. CI builds with Java 17, packages, reports coverage, checks sensitive paths and verifies Docker startup fails without required configuration. The workflow has no cloud deployment credentials or hooks. After separate authorization, consider Render's **After CI Checks Pass** mode (`checksPass`) for the linked branch and verify required checks participate before enabling. Keep manual deployments for Stage A. [Blueprint automatic deploy settings](https://render.com/docs/blueprint-spec#autodeploytrigger)

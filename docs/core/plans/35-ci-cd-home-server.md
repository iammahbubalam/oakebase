# Plan 35 - CI that is green, and a push-to-production pipeline for the home computer behind a Cloudflare Tunnel

> **Superseded in part by plan 37 (2026-10-19):** the images are built in GitHub and deployed by digest; the server no longer builds.

> **Layout superseded by plan 36 (2026-10-19, proposed):** the server becomes one clone of the repo with `env/` files; the gates, boot check, tunnel, backup, smoke test and rollback described here stay.

Status: **proposed 2026-10-19, revised the same day after inspecting the target machine - stop for the owner's "go"** (project rule: plan before code). Origin: the owner's question "is production deployment ready", then "check the CI, I will push, it will build, then deploy to a separate computer exposed with a Cloudflare tunnel".

> **Built 2026-10-19: slices 1-3 (the repository side). Slice 4 (the machine, the tunnel, the first real deploy) waits for the owner.** What differed from the plan while building, each measured:
> 1. **Caddy is removed from the compose file altogether** (the owner asked why it was still there: it only ever served a machine with a public address); the Cloudflare Tunnel is the one and only way in, a normal service of the stack. `release.sh` refuses an empty `TUNNEL_TOKEN`; `NO_TUNNEL=1` starts just db, backend and web for rehearsals. The token is `${TUNNEL_TOKEN:-}` in the compose file so the checks that start only those three services need none.
> 2. **The smoke target is `https://$SITE_ADDRESS`**, not a new `PUBLIC_URL` variable (one name for the hostname).
> 3. **Rehearsed locally end to end** (`release.sh` against a throw-away project): first release, a deliberately broken release (the backup is taken, the backend never becomes healthy, the previous build is started again, exit 1, `.deployed` unchanged), a good release, and the missing-token refusal. **The rehearsal found a real bug in my script** (`set -e` + `pipefail` made it exit silently on the first optional setting that is absent); fixed and re-run.
> 4. **`ci-boot-check.sh` takes a tag** (builds a throw-away one and removes it, or checks the images the pipeline built with `BOOT_NO_BUILD=1 TAG=...`); the break test (the old `wget` probe put back) makes it fail on "all became healthy".
> 5. `core.yml` lost its registry `publish` job and the four workflows lost their push-to-`main` trigger and gained `workflow_call`: `release.yml` is the only thing a push to `main` starts. Their concurrency groups became literal names (inside a called workflow `github.workflow` is the caller's name, so the shared group would have made the gates cancel each other).
> 6. `.github/actionlint.yaml` registers the `oakebase-prod` runner label; actionlint is clean on all five workflows.

**Goal:** `git push` to `main` -> every gate passes on that exact commit -> images are built once, on the target machine -> the target machine starts those images, backs up the database, starts them, proves them with a smoke test, and **rolls back by itself if the proof fails**. No inbound port is opened on the home network; there is no VM.

## 1. What I measured (2026-10-19)

The three gates on `main` have been **red** at `eba5cc3`, the head of `main`; `web-build` has been red since 2026-10-11 and `deploy-checks` since it was added. Nobody noticed, because nothing is deployed from them yet. A rehearsal of the production containers (`deploy/docker-compose.yml`, throwaway secrets, own project name, no host ports, torn down afterwards) found two more faults CI could not see.

| # | Where | What fails | Cause (measured) | Owner of the fix | Status |
|---|---|---|---|---|---|
| 1 | `core-build` | `CatalogApiIT.Uoms.crud` | The unit list is global and paged at 50 by code; the shared test database now holds more than 50 units, so the new unit is on page 2. Passed locally by luck of order. | backend | **fixed** (walks the cursor), 36/36 green |
| 2 | `web-build` | 91 x `TS2304 Cannot find name 'PageProps'` | `pnpm check` runs `scripts/new-object.mjs --check`, which calls `tsc --noEmit` without `next typegen` first. Passes on a developer machine only because a leftover `.next/types` exists. | **frontend** (`web/`) | open - B-015 |
| 3 | `deploy-checks` and the web image | `ERR_PNPM_LOCKFILE_CONFIG_MISMATCH` | `web/Dockerfile` copies `package.json` and `pnpm-lock.yaml` but not `pnpm-workspace.yaml`, where the lockfile's `overrides` live. The image cannot be built, so a first deploy fails. | **frontend** (`web/`) | open - B-015; verified: with the file copied the image builds |
| 4 | `deploy/docker-compose.yml` | backend stays `unhealthy` forever, so the web container never starts | The health check calls `wget`; the `eclipse-temurin:25-jre` image has neither `wget` nor `curl`. The backend itself is fine (migrated through `V19`, created the admin, up in 9 s). | deploy kit | open - slice 1; verified: a `bash`/`/dev/tcp` check works with nothing installed |
| 5 | CI as a whole | no job ever starts the **production** images | `web-e2e` boots the backend with the `dev` profile; `deploy-checks` only builds the web image and validates files. Faults 3 and 4 are exactly what such a job finds. | CI | open - slice 1 |

**Proven fine in the rehearsal** (so the pipeline can rely on it): with 3 and 4 patched, `db`, `backend` and `web` all reach `healthy` together; the prod profile boots on `V1`-`V19` including the `CONCURRENTLY` index; the bootstrap admin signs in; `/v3/api-docs` is 404; the web sends CSP, `X-Frame-Options: DENY` and `geolocation=(self)`; **sign-in is rate-limited per client address** (20 wrong sign-ins from one address -> 429; a second address unaffected; a forged extra hop does not dodge it); `deploy/backup.sh` + `restore-check.sh` produce and restore a dump (files `600`, directory `700`).

## 1b. The target machine (inspected read-only over `ssh prod`, 2026-10-19)

`server`, user `deploy`, folder `~/oakebase` (exists, empty). **Ubuntu 24.04, `aarch64` (ARM64 - an ARM64 server)**, 20 cores, 121 GB RAM, 2.5 TB free. Docker 29.2 + compose v5.0 + buildx, enabled on boot; `deploy` is in the `docker` group. **No `sudo`** (it asks for a password), but systemd *linger* is on, so user services survive logout and reboot. Outbound HTTPS to GitHub, Docker Hub, Maven and npm works. `git`, `curl`, `openssl` present; `cloudflared` and `rclone` are not installed on the host (the tunnel runs as a container).

It is a **shared machine**: about 20 containers already run (Coolify, Memento, MLflow, a Qdrant, a student Jupyter behind its own Cloudflare tunnel, ...). No Oakebase production is running; leftovers of the dev stack exist (`oakebase-pgadmin` container, an `oakebase` network). Nothing in this plan stops, restarts or edits anything that is not Oakebase's.

What that changes:

- **ARM64 decides where images are built.** GitHub's free hosted runners are x86; an image built there does not run here, and the arm64 hosted runners are not free for private repositories. So **the images are built on the target machine itself, natively** (fast: 20 cores). That removes the registry, its 500 MB quota and the pruning job from the first draft - the same machine builds and runs, and the last 5 builds stay as local images for instant rollback.
- **No sudo** -> the GitHub runner runs as a *user* systemd service (`systemctl --user`), not a system one. It runs as `deploy`, who is in the `docker` group, which is root-equivalent on that machine: acceptable only because the repository is private and the runner receives nothing but pushes to `main` (never pull requests). If you would rather not give a runner that reach on a machine shared with other projects, say so and the deploy becomes a script you run yourself (`ssh prod '~/oakebase/deploy/release.sh <sha>'`).
- **Shared RAM** -> the Oakebase containers get memory caps, and the JVM is told to size itself from the cap (`-XX:MaxRAMPercentage`). Without a cap a JVM on a 121 GB host takes up to a quarter of it (about 30 GB).
- **x86 gates, arm64 proof.** Tests keep running on hosted x86 runners; the new `prod-boot` job runs **on the target machine**, so the arm64 production images are what get proven (Java, Node, PostgreSQL 18, the Next.js standalone build are all multi-arch; this is confirmed by that job, not assumed).

## 2. Design

```
 git push main
      |
      v
 GitHub Actions  (release.yml)
   gates on this commit, hosted x86 runners, in parallel:
        core-build | dependency-scan | web-build | deploy-checks | web-e2e
      |  all green
      v
   deploy job  -> runs on the target machine (self-hosted runner, outbound connection only, user service)
        1. build both images natively (arm64), tag = commit sha
        2. prod-boot: start the new images in a throwaway project, prove they work, tear down
        3. deploy/release.sh <sha>:  backup -> up -d --wait -> smoke -> (fail: previous sha)
                                                                       |
 browser --https--> Cloudflare --tunnel--> cloudflared (container) --http--> web:3000 --> backend:8080 --> db
```

Decisions (each has a default; "go" accepts all):

1. **Build on the target, once, then test and run that same image.** What is proven is what runs. Rollback is `up -d` of the previous sha's local image (seconds).
2. **A self-hosted runner on `prod` runs only the build/prove/deploy job**, as a user service, label `oakebase-prod`, workspace under `~/oakebase-runner/`. Triggered only by pushes to `main`, one at a time (`concurrency`), never by pull requests.
3. **No secrets in GitHub.** Every real secret (database password, JWT key, admin password, tunnel token) lives in `~/oakebase/deploy/.env` on the machine (mode 600); the pipeline syncs code and scripts into `~/oakebase/deploy/` and never touches `.env`, `backups/` or the data volume.
4. **Cloudflare Tunnel replaces Caddy.** Cloudflare terminates TLS; a `cloudflared` container (remotely-managed tunnel, token in `.env`) forwards to `web:3000`. **It publishes no host port at all**, so nothing collides with the other 20 containers. Caddy is not started in this mode: it would overwrite the client address and put every user in one rate-limit bucket (measured). The real client address arrives in Cloudflare's `X-Forwarded-For` and passes through the web app (`TRUST_PROXY=1`). In the Cloudflare dashboard you turn on **Always Use HTTPS** and **HSTS**; `smoke.sh` checks both from outside, so a missed toggle fails the deploy. The tunnel must be *its own* tunnel (its own token), not the student one.
5. **Automatic rollback is for code, not data.** If the smoke test fails, `release.sh` restarts the previous sha. Migrations are forward-only and additive (`docs/core/MIGRATIONS.md`), so the previous code runs on the new schema. If a migration is itself the problem, the pre-deploy backup is the restore point (manual, documented).
6. **Resource caps.** `db` 4 GB, `backend` 3 GB (`-XX:MaxRAMPercentage=60`), `web` 1 GB, `cloudflared` 256 MB; CPU unrestricted. Easy to change in `.env`.
7. **The gate includes the end-to-end suite** (about 12 minutes, in parallel, so a push takes roughly 20 minutes to go live including the arm64 build). *Drop one line in `release.yml` to skip it.*
8. **Docs-only pushes do not deploy** (`paths-ignore: docs/**, **/*.md`).

## 3. Slices (each reviewable on its own; I stop after each)

| # | Slice | Files |
|---|---|---|
| 1 | **Make it green and prove the production images boot.** Backend health check without `wget`; JVM memory flags; a script `deploy/ci-boot-check.sh` that starts `db`+`backend`+`web` from the real images with throwaway secrets in its own project name, runs a sign-in, the rate-limit and docs-off checks, `backup.sh` + `restore-check.sh`, and tears down. The two `web/` fixes come from the frontend session (B-015). | `deploy/docker-compose.yml`, `core/Dockerfile`, `deploy/ci-boot-check.sh` (new) |
| 2 | **One pipeline.** `release.yml` calls the existing workflows (`workflow_call`) as gates, then the self-hosted job (build -> prod-boot -> release). The push-to-`main` triggers and `core.yml`'s registry `publish` job move into it so a push does not run everything twice; pull requests keep the current gates. | `.github/workflows/{release,core,web,deploy-checks}.yml` |
| 3 | **Tunnel mode and the release script.** `deploy/docker-compose.tunnel.yml` (adds `cloudflared`, Caddy off, memory caps), images tagged by sha with the last 5 kept, `deploy/release.sh` (backup -> up -> smoke -> rollback), a `.deployed` marker, README section "On the shared machine behind a Cloudflare Tunnel" (runner as a user service, the Cloudflare clicks, off-site backup). | `deploy/*`, `docs` |
| 4 | **First deploy and a failure drill (with you, over `ssh prod`).** I install the runner as a user service and lay out `~/oakebase`; you create the tunnel and paste its token; I deploy the real commit, then push a deliberately broken commit and we watch it roll back, then `restore-check.sh`. | none (a checklist) |

## 4. What you do by hand (only slice 4)

In **Cloudflare**: Zero Trust -> Networks -> Tunnels -> create a tunnel for Oakebase -> copy its token; add a public hostname `erp.yourdomain` -> `http://web:3000`; turn on Always Use HTTPS and HSTS for the zone. Hand me the token by writing it into `~/oakebase/deploy/.env` yourself (I will not ask you to paste it into chat). In **GitHub**: create the `production` environment (optional: required reviewer for a manual approve button). Everything on the machine I do over `ssh prod`, announcing each step first; I will not use `docker` commands that touch containers outside the `oakebase-*` names.

## 5. Risks, stated plainly

One machine, one disk, your power and internet are the uptime - and the machine is shared with other projects, so a heavy job elsewhere (a training run, a full disk: 78 GB of images and 78 GB of volumes are already there) can slow or fill Oakebase's disk. Keep a **second copy of the backups off the machine** (user-level `rclone` to a cloud bucket, or a second disk; the machine has neither today), enable an uptime monitor on the public address, and watch free disk. The tunnel makes the site reachable from anywhere; it does not make it highly available. Data-at-rest: check that the disk is encrypted if the books are sensitive.

## 6. Out of scope

A second machine or hot standby; blue-green deploys (one machine: a few seconds of restart per release); a container registry (not needed while one machine builds and runs); Cloudflare Access / WAF rules (worth adding later in front of `/login`); the quick-sale tail latency finding in `docs/core/PERFORMANCE.md` (its own plan); changes to application code.

## 7. How you verify it by hand

1. Slice 1: the `deploy-checks` run on `main` is green, including `prod-boot`.
2. Slice 2: push a one-line change under `core/`; one pipeline run shows the gates, then the build/prove/deploy job on `prod`.
3. Slice 4: after the first deploy, `https://erp.yourdomain/login` loads, you sign in, `ssh prod 'docker compose -p oakebase-prod ps'` shows `healthy`; push a commit that makes the backend fail to start -> the job goes red and the site keeps serving the previous version; `deploy/restore-check.sh` passes.

## 8. Open questions (defaults apply on "go")

1. **Is the runner on `prod` acceptable?** (It runs as `deploy`, docker group, on a machine shared with other projects; repo private, pushes to `main` only.) *Default: yes. Alternative: no runner - you run `release.sh` yourself over ssh.*
2. **Do you have a domain on Cloudflare** for the public address (e.g. `erp.yourbusiness.com`)? Needed in slice 4; nothing before it depends on the answer. *Default: you create the tunnel and hostname then.*
3. Gate on the 12-minute end-to-end suite? *Default: yes.*
4. A manual approve button before each release? *Default: no - a green push deploys.*
5. Off-site backup target (cloud bucket or a second disk)? *Default: document both, decide at slice 4.*

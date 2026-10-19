# Plan 37 - Production-grade CI/CD and deployment (replaces the build-on-the-server design of plans 35/36)

Status: **approved by the owner 2026-10-19** (decisions in section 3); built phase by phase - see the "Build notes" at the end and `docs/core/PROGRESS.md`. Plans 35 and 36 stay as history; their build-on-the-server layout is superseded by this plan.

## Context

The owner wants a "Google-grade", clean, secure deployment: push to `main` -> tested -> built once -> the same artifact runs on the server behind a Cloudflare Tunnel; no messy files. Today the pipeline builds the images **on the production machine** and the first release has not happened yet (the last run stopped at a red web gate, so nothing was deployed). The audit below found one blocker, several supply-chain and runtime-hardening gaps, and a few cleanliness issues. Decisions the owner already made are in section 3.

## 1. Audit findings (all measured; severity = what it risks if left)

| # | Area | Finding (evidence) | Sev | Fixed in |
|---|---|---|---|---|
| 1 | CI health | The web gate failed on the last run: `web/src/data/query/cursor-list.test.tsx > useCursorList > loads more until the end` (expected `[a1,a2,b1,b2,c1]`, got `[a1,a2]`) - a timing-sensitive test. A flaky gate blocks (correctly) every deploy. | **High, blocker** | P0 |
| 2 | Artifact | The production machine **builds** the images (ARM). Not "build once, promote the same artifact", loads a shared host, and no image is ever scanned, signed or attested. GitHub now offers free-tier ARM runners for private repos (`ubuntu-24.04-arm`, 2 vCPU) - so the build can move to GitHub. | **High** | P1 |
| 3 | Supply chain | Base images float (`eclipse-temurin:25-jdk/jre`, `node:24-alpine`, `postgres:18`); no OS-level CVE scan of images (only a Maven runtime SBOM scan + `pnpm audit`); no SBOM, provenance or signature. | **High** | P1, P2 |
| 4 | Workflows | Actions pinned by **mutable tags** (`@v4`, `@v5`; one `checkout@v4` among `@v5`); repo setting `sha_pinning_required=false`, `allowed_actions=all`; **4 of 5 workflows declare no `permissions:`** (they rely on the repo default `read`); no static analysis of workflows; **Dependabot alerts disabled**, Dependabot updates cover only `maven` + `github-actions` (not `docker`, not `npm`/pnpm). | **High** | P0, P2 |
| 5 | Runner | A self-hosted runner as `deploy` (docker group = root-equivalent) on a shared host where two other users also have docker access. Rootless Docker is not possible without sudo (`newuidmap`, `slirp4netns`/`pasta` missing; AppArmor restricts unprivileged user namespaces). | Med | **accepted risk** |
| 6 | Secrets | Secrets reach containers as environment variables (visible in `docker inspect`). | Med | P0 (rotate), P3 |
| 7 | Containers | No `read_only`, `cap_drop`, `no-new-privileges`, `pids_limit`; **one flat network**: the web app and the tunnel can reach the database port. | Med | P3 |
| 8 | Database | Default Postgres settings under a 4 GB limit (`shared_buffers` 128 MB); backups **not scheduled**, not encrypted, not off-site, restore never drilled automatically. | Med | P3, P4 |
| 9 | Observability | No uptime monitor, no alerting, no dead-man's switch for backups; the host has no monitoring stack. | Med | P5 |
| 10 | Edge | The public hostname has no DNS record yet; HTTPS/HSTS depend on Cloudflare toggles not yet set; the app itself sends no HSTS (defence in depth); no WAF/rate-limit rules at the edge. | Med | P0, P5 |
| 11 | Hygiene | Two compose files (root `docker-compose.yml` = dev, `deploy/docker-compose.yml` = prod); a flat `deploy/` of 12 scripts; `core/` has **no `.dockerignore`** (the build context includes `target/`); ops knowledge split across plan 35, plan 36 and the README. | Low | P2, P6 |
| 12 | Governance | Free plan: no branch protection, rulesets, required reviews or secret scanning - a push to `main` deploys if the gates pass. | Info | **accepted**, compensated in P2 |

**What is already good and stays:** per-address login rate limit (proven through the real stack), actuator and API docs not public, the BFF forwards only `/api/v1/**` (never auth paths), non-root app containers, CSP and security headers, forward-only migrations frozen by a test, a non-superuser database role proven under `V1`-`V19`, backup before every release, a rehearsed rollback, the production boot check, host log rotation (10 MB x 3).

## 2. Target design

```
 git push main
   |
   v
 GATES (GitHub x86 runners, parallel):  backend | web | e2e | dependency scan | deploy-kit lint (actionlint, zizmor, shellcheck)
   |  all green
   v
 BUILD  (GitHub ARM runner, native)    build core + web  ->  push ghcr.io/agnoslimited/oakebase-{core,web}@sha256:...
   |                                    + SBOM + keyless Sigstore signature of each digest (cosign, GitHub OIDC)
   v
 SCAN   Trivy on the exact digests: fail on HIGH/CRITICAL with a fix available
   |
   v
 PROVE  (ARM runner)  boot check on the exact digests (deploy/ci-boot-check.sh, reused)
   |
   v
 DEPLOY (self-hosted runner on prod, outbound only)
        1 Update   ~/oakebase -> this commit (compose + scripts; short-lived token, nothing stored)      [existing]
        2 Verify   cosign verify of both digests against this repo's workflow identity, ref and commit  (fail closed)
        3 Pull     by digest (job token, read-only)
        4 Release  backup -> start -> smoke test the public address -> previous digests on failure       [existing release.sh, digest-based]
        5 Record   tag the commit prod-YYYYMMDD-HHMM; GitHub Deployment status
```

Immutable artifacts, deployed **by digest**; the folder `~/oakebase` still always shows the running commit; no builds and no source compilation on the production machine; no secrets in GitHub.

## 3. Decisions (made by the owner, 2026-10-19)

1. **Option A**: build in GitHub, pull on the server. 2. **Stay on the free GitHub plan**: compensating controls only (P2). 3. **Shared-host isolation accepted** (two other users are trusted). 4. **Secrets: keep `make sync-env`** (plain files, mode 600), but mounted as files, not env vars (P3). 5. **RPO 24 h**: nightly encrypted dump + one before every release, off-site.

## 4. Phases (each is one reviewable slice; I stop for approval after each)

**P0 - Unblock and switch on the basics (small).** Fix the flaky `cursor-list.test.tsx` (frontend session via a board thread; root-cause the missing `await`/timer, no blind retry). You: create the Cloudflare public hostname `erp.example.com -> http://web:3000`, Always Use HTTPS + HSTS; **rotate the tunnel token** and `make sync-env`; enable **Dependabot alerts and security updates** in the repo settings (free).

**P1 - The artifact pipeline.** Files: `.github/workflows/release.yml` (new jobs `build` on `ubuntu-24.04-arm` with `docker/build-push-action` + buildx GHA cache + `provenance`/`sbom`, `attest`, `scan`, `prove`; `deploy` on the self-hosted runner), `deploy/docker-compose.yml` (`image: ${CORE_IMAGE}` / `${WEB_IMAGE}`, digests, local-build fallback for dev), `deploy/release.sh` (digest state `.release` = current + previous; rollback by digest; reuse the existing rollback, backup, smoke logic), new `deploy/pull.sh` (verify + pull; replaces `build.sh`), `deploy/ci-boot-check.sh` (accept image references), `Makefile` (`make release` = pull + release). On the server install `cosign` or `gh` as a user-level binary (no sudo) to verify attestations. Registry: GHCR, private, `packages: write` only on the build job; the server pulls with the job's own token (no stored credential); a weekly cleanup keeps the newest 10 versions (the free storage allowance is unconfirmed - check the billing page).

**P2 - Pipeline hygiene (supply chain).** Pin every action to a full commit SHA with a version comment (Dependabot keeps them current) then switch the repo to `sha_pinning_required` and `allowed_actions: selected`; explicit minimal `permissions:` on every workflow and job (`id-token`/`attestations` only on the attest step); `timeout-minutes` and `concurrency` everywhere; a lint job (`actionlint`, `zizmor`, `shellcheck`); Dependabot adds `docker` (core, web, deploy) and `npm` (web); base images pinned by digest; `core/.dockerignore`; BuildKit cache mounts for Maven/pnpm; `HEALTHCHECK` in `core/Dockerfile`. Compensating controls for the free plan, written in the runbook: 2FA/passkey on the owner account, signed commits, deploy only from `main`, the `production` environment restricted to `main`, the runner label used only by `release.yml`.

**P3 - Runtime hardening.** Compose: `read_only: true` with tmpfs for `/tmp` (and the minimum writable paths for Postgres and Next.js), `cap_drop: [ALL]` (add back only what an entrypoint needs), `security_opt: no-new-privileges`, `pids_limit`, explicit `logging` limits, `stop_grace_period`; **three networks**: `data` (internal: db, backend), `app` (internal: backend, web, cloudflared), `egress` (cloudflared only) - so only the tunnel has internet and nothing but the backend can reach the database; Postgres tuned for the 4 GB limit (`shared_buffers`, `effective_cache_size`, `work_mem`, `max_connections` sized to the pool, slow-query log). **Secrets as files**: compose `secrets:` from `env/secrets/` (mode 600), read by Spring through `spring.config.import=configtree:`, by Postgres through `POSTGRES_PASSWORD_FILE`, and by the web app's server config; the env-var path stays as a fallback; a small `core` and `web` change with tests (frontend owns `web/`: board thread). Extend `ci-boot-check.sh`: no secret in `docker inspect` output, read-only root filesystems, the database unreachable from the web container, capabilities dropped.

**P4 - Data protection.** Nightly backup at 02:30 by a `systemd --user` timer (not crontab) plus the existing one before each release; dumps encrypted with `age` (public key in the repo, private key kept offline by the owner) and copied off the machine with `rclone` (target to be chosen at that slice: cloud bucket or a second disk - the machine has neither today); retention 14 daily + 8 weekly; a dead-man's-switch ping (healthchecks.io) after every successful backup; a monthly automated `restore-check` timer with its own ping; documented **RPO 24 h / RTO 4 h** and one rehearsed rebuild on a scratch host (the tunnel reconnects from any host with the same token, DNS does not change). Point-in-time recovery (WAL archiving) is deliberately out of scope.

**P5 - Observability and the edge.** An external uptime monitor on `/login` with a keyword check and email alert; GitHub failure emails for the pipeline; Cloudflare: managed WAF rules, a rate-limit rule on the login and write paths, minimum TLS 1.2, HSTS; Cloudflare Access (email gate for staff) offered as an option, not assumed; an HSTS header from the web app itself (`web/next.config.ts`, board thread); a one-page SLO (99.5 % monthly availability, the error budget), and runbooks: deploy, rollback, restore, rotate each secret, tunnel down, disk full.

**P6 - Repository and documentation hygiene.** `deploy/` becomes `deploy/{compose.yml, bin/, ci/, postgres/, README.md}` (operator scripts in `bin/`, pipeline-only scripts in `ci/`); the dev compose file moves from the root to `docker/compose.dev.yml` (update `Makefile` and `scripts/stack.sh`); one authoritative `docs/ops/DEPLOYMENT.md` plus an ADR replace the scattered plan 35/36/README text; plans 35 and 36 marked superseded; PROGRESS entry; no generated or machine-specific file tracked (checked: none today).

## 5. Accepted risks (explicit, from the owner's answers)

Other docker-group users on the server can read Oakebase's runtime secrets; a push to `main` deploys if the gates pass (no required review on the free plan); a single host is a single point of failure; up to 24 h of data lost in a disk disaster; secrets are plain files (mode 600) and must be rotated on any leak; ARM builds on a 2-vCPU runner are slower than the server's 20 cores (the cache offsets most of it).

## 6. Out of scope

WAL archiving / PITR; SOPS+age; rootless Docker or a dedicated host; high availability; distroless images; Kubernetes; anything in application behaviour.

## 7. Verification (acceptance, per phase and end to end)

- **P0:** the web gate is green on three consecutive runs; `getent hosts erp.example.com` resolves; `smoke.sh` passes through the tunnel.
- **P1:** a push produces one run whose logs show: gates -> build -> scan -> prove -> deploy; the server runs the **digest** the build job printed (`docker inspect`), no `docker build` appears in the deploy job, `~/oakebase` is at the pushed commit. **Failure drills:** (a) an image whose attestation is missing or from another workflow is **refused**; (b) a commit that stops the backend starting is rolled back by digest, the previous version keeps serving, the folder returns to the running commit; (c) a high-severity base-image CVE fails the scan before anything is pushed to the server.
- **P2:** `actionlint`/`zizmor`/`shellcheck` clean; every `uses:` is a 40-character SHA; the repo setting `sha_pinning_required` is on and the pipeline still passes; Dependabot opens PRs for `docker` and `npm`.
- **P3:** the extended boot check passes (no secret in `docker inspect`, read-only filesystems, database unreachable from web, capabilities dropped); `load` baseline (`make load`) not worse than `docs/core/PERFORMANCE.md`.
- **P4:** a backup appears on the off-site target, is decrypted with the offline key and restores (`restore-check.sh`); the dead-man's-switch alerts when a backup is skipped on purpose; the scratch-host rebuild drill is timed.
- **P5:** stopping the web container raises an alert within the monitor's interval.
- **P6:** a fresh clone builds and deploys using only `docs/ops/DEPLOYMENT.md`.

## 8. Reuse (nothing rewritten that already works)

`deploy/ci-boot-check.sh` (19 checks, now also run against the exact digests), `deploy/release.sh` (backup -> start -> smoke -> rollback, moved to digests), `deploy/lib.sh`, `deploy/backup.sh`, `deploy/restore-check.sh`, `deploy/smoke.sh`, `deploy/psql.sh`, `deploy/postgres/init-app-role.sh`, `.github/actionlint.yaml`, the existing gate workflows (`core.yml`, `web.yml`, `web-e2e.yml`, `deploy-checks.yml`) called by `release.yml`.

## 9. Order and size

P0 (hours) -> P1 (1-1.5 days) -> P2 (0.5 day) -> P3 (1 day) -> P4 (0.5-1 day) -> P5 (0.5 day) -> P6 (0.5 day). P0 and P1 give the first real, artifact-based deploy; the rest raise the bar without blocking it.

## Build notes

(Appended as each phase is built: what differed from the plan, what was measured.)

### P0 (2026-10-19) - done except the owner's two actions
- The flaky test is diagnosed and handed to the frontend (thread **B-016**): `useCursorList` test asserts after `await act(...)` but TanStack Query hands data to React through its own notify batching, which `act` does not wait for; fix = `waitFor` on the outcome, no blind retry.
- **Dependabot alerts and security updates switched on** (repo settings, free); 0 open alerts at the time.
- **Still the owner's:** the Cloudflare public hostname (no DNS record at the last check), Always Use HTTPS + HSTS, and rotating the tunnel token.

### P1 (2026-10-19) - the artifact pipeline, built; the GitHub side can only be proved by the first real run
- **New/changed:** `.github/workflows/release.yml` (gates -> `build` on `ubuntu-24.04-arm` with buildx cache, SBOM, `provenance: mode=max` and a signed **attestation** via `actions/attest-build-provenance` -> `scan` (Trivy `0.76.0`, HIGH/CRITICAL with a fix fails; `.github/trivy.ignore` empty, expiry-dated entries only) -> `prove` (boot check on the exact digests, ARM) -> `release` on the server runner -> `record` tags `prod/<date>-<time>` with the only `contents: write` token in the workflow); every new action is pinned to a commit SHA; `permissions: {}` at the top and per-job grants.
- `deploy/pull.sh` (resolve digests from the commit's tag or take them from the pipeline; **verify** with `gh attestation verify --repo --signer-workflow .../release.yml --source-ref refs/heads/main --source-digest <commit> --bundle-from-oci`; pull by digest; private `DOCKER_CONFIG` so the shared machine's `~/.docker` is never touched; foreign or malformed references refused first), `deploy/install-tools.sh` (the GitHub CLI, version and SHA-256 pinned, no sudo), `deploy/release.sh` (state in `deploy/.release/{current,previous,candidate}.env`; rollback by digest; images of other releases deleted), `deploy/deploy.sh <commit>` (by hand, any past commit), compose `image: ${CORE_IMAGE:-oakebase-core:local}`; `deploy/build.sh` removed.
- **Rehearsed locally with a throw-away registry and a stand-in `gh`:** verification failing -> nothing pulled, no candidate, exit 1; a foreign registry or a short digest refused before anything else; verification passing + digests resolved from `sha-<commit>` tags; first release; a broken release -> backup -> rollback to the previous **digest** (the running container's image checked); a good release -> previous = the old commit, other images deleted. The boot check still passes through its local-build path (19 checks).
- **Not provable here (first real run will):** the ARM runner build, the Sigstore attestation for a private repo, `gh attestation verify --bundle-from-oci` against GHCR, the Trivy scan of the real images, the GHCR pull from the server. If a step fails, the job goes red and nothing is deployed (fail closed).
- **Corrected while writing:** the boot check has 19 checks, not the 21 I wrote in plans 35/36 and PROGRESS.

### P1 correction (2026-10-19) - the first real run found a platform limit; signing mechanism changed
- **What happened:** release run `bb02c9f` built and pushed both images in under three minutes, then `actions/attest-build-provenance` failed: *"Feature not available for the agnoslimited organization. To enable this feature, please upgrade the billing plan, or make this repository public."* GitHub's build attestations are not available for a private repository on the free plan - the audit had not checked this, and I had assumed it from the documentation of the action. Nothing was deployed (the job failed before scan, prove and release).
- **Change (mechanism only; the guarantee is the same):** `cosign sign --yes <image>@<digest>` (keyless: GitHub's OIDC token is exchanged for a short-lived Sigstore certificate; no key exists to store or leak; cosign `v3.1.3`, installer action pinned to a SHA) and `deploy/pull.sh` runs `cosign verify` with `--certificate-oidc-issuer https://token.actions.githubusercontent.com`, `--certificate-identity https://github.com/<repo>/.github/workflows/release.yml@refs/heads/main`, `--certificate-github-workflow-{repository,ref,sha}` (the sha being the commit being deployed). `deploy/install-tools.sh` now installs cosign (SHA-256 pinned from the release's own checksums file) instead of the GitHub CLI. The images also carry `org.opencontainers.image.source`/`revision` labels so the registry links the package to the repository.
- **Trade-off, accepted by default (tell me if not):** a keyless signature is recorded in Sigstore's **public** transparency log (Rekor). It reveals that the repository `agnoslimited/oakebase` exists, its workflow path and commit SHAs - never any source or image content. The alternative that avoids that is a signing key kept as a GitHub secret (against the "no secrets in GitHub" rule).
- **Verified here before pushing:** the real `cosign` binary refuses unsigned images through `pull.sh` (exit 1, no candidate written); installed on the server by the pinned installer (user-level, no sudo), it verifies a real GitHub-signed public image (Trivy's) with that project's identity and **refuses it with ours** - proving the TUF root, the transparency log and the certificate chain work from the machine; the full release rehearsal (verify fail/pass, release, broken release -> rollback, good release) passes with the verification stubbed (only a real run can sign). Also found and fixed: the tag -> digest lookup used a `--format` template that does not work for image indexes (now the sha256 of the raw manifest, checked equal on a real multi-platform image).
- **Still only a real run can prove:** the signing step itself, the Trivy scan of the real images, the registry pull from the server by the job token, `record`.

### P1 speed (2026-10-19) - the first real run took ~25 minutes before anything could be deployed
- **Measured (run `39233547131`):** end-to-end gate 12.7 min, web gate 11.6 min, ARM build 4.7 min, backend gate 4.4 min, deploy-kit boot gate 3.7 min; the old order was serial (all gates, then build, then scan/prove, then release).
- **Change:** `build` (and so `scan` and `prove`) no longer waits for the gates; `release` waits for **all** of them (explicit `if:` on every result, since a skipped job would otherwise skip the release silently). Expected: about 17 min to go live on a normal push. New **`workflow_dispatch` input `skip_gates`** (manual, main only): the four test gates are skipped, everything else still runs, so a deployment can be tried in about 10-13 minutes.
- **What a signature now means:** "built by this workflow from this commit", not "tested"; "tested" is enforced by the release job's condition. A commit whose tests failed can therefore have signed images in the registry; they are never deployed by the pipeline, but `deploy/deploy.sh <commit>` by hand would accept them. (A second "gates passed" signature added by a promote job would close that; not done: not worth the complexity yet - say if you want it.)
- The same timings (scan, prove, release on the server) are not measured yet; the estimates above are the measured build and gate times plus my expectation for the rest.

### Gate speed (2026-10-19) - the web check and the end-to-end gate were the whole wait
- **Measured (run `39233547131`):** web gate 11.6 min = ESLint **262 s** (no cache) + Vitest **285 s** (225 files, jsdom set-up 61 % of it) + `next build` 57 s + the rest ~60 s, all one after the other; end-to-end gate 12.7 min = tests **561 s** on **one** Playwright worker + ~3 min set-up (backend build 65 s, web build 68 s, backend start 24 s, containers 18 s).
- **Web (`.github/workflows/web.yml`):** four parallel jobs - `lint · format` (ESLint with a **restored result cache**, lint fixtures, generator self-test, Prettier), `types · generated files`, `unit tests` in **4 Vitest shards**, `build · budget · audit` - on a shared composite action (`.github/actions/web-setup`). `pnpm check` stays the developer's one command; **`.github/scripts/check-web-ci-coverage.py` fails the lint job if any check in package.json's `check` script is not run by the workflow** (negative-tested: removing `format:check` from the workflow fails it), so splitting cannot silently drop a check.
- **End-to-end (`web-e2e.yml`):** **3 shards**, each on its own runner with its own PostgreSQL and its own stack (the Playwright config already says each spec owns its data); the web app is built **while** the backend jar builds. Checked without a browser: `playwright test --list --shard=i/3` puts the auth set-up in every shard and splits 80 / 78 / 70 tests (12 / 16 / 18 files).
- **Expected:** web gate about 4.5 min cold (ESLint dominates), 2-3 min when the ESLint cache is warm; end-to-end about 6-7 min; the slowest gate is now about 6-7 min instead of 12.7, so a normal push takes about 11 min to go live (was 25 serial, 17 after the parallel build). These are estimates from the measured steps; the first run measures them.
- **Risk to watch on the first run:** a spec file that quietly depends on data created by another file would fail in whichever shard lacks it (it would have passed on one worker). A failing shard names the spec; fix the dependency, or revert that workflow to one shard.

### Deployment files only on the machine (2026-10-19) - correcting a leftover of the build-on-the-server design
- **What was wrong:** the Update step fetched the **whole repository** (2,237 files, 15 MB of application source) into `~/oakebase`, although the agreed design is "GitHub builds; the server only pulls the image and runs it with the env files and the deployment files". The full clone was a leftover of plans 35/36, where the machine built the images. Found by the owner's question.
- **Change:** a **sparse, blob-less** fetch (`remote.origin.promisor`, `--filter=blob:none`, `git sparse-checkout set --no-cone /deploy/ /Makefile /.gitignore`). `.gitignore` stays so `git clean` respects `env/` and `backups/`; `git clean` also names `env/`, `backups/`, `deploy/.release/` and `deploy/.deployed` explicitly, so the machine's state is protected twice; the step fails if `core/` or `web/` ever appears.
- **Measured in a scratch HOME against the real repository (the workflow's own step text, run twice):** 17 files in the folder; `.git` 624 KB with 2,216 file contents deliberately not downloaded; `env/` and `backups/` preserved; a stray file and a stray directory removed; no credential in `.git/config`; `git status` clean; `docker compose config` valid, `release.sh`/`pull.sh`/`make release` all work without `core/` and `web/`.

### First real prove failure (2026-10-19, run on `b71eb9a`): the web health probe was redirected
- **Symptom:** `prove · boot check (ARM)` failed - db and backend healthy, web "Ready" but never healthy. The run before (`b8e71a3`, with Copilot's npm removal) passed prove and scan; only `web/src/proxy.ts` (Copilot PR #18) differed.
- **Cause (reproduced on the real image):** the new "redirect when `x-forwarded-proto` is `http`" answers a header-less request with `307 -> https://0.0.0.0:3000/login`, so Docker's `wget` probe failed (it then tried TLS on a plain port). With `X-Forwarded-Proto: https`, as the Cloudflare Tunnel sends, the page is `200` with HSTS.
- **Fix on the pipeline side:** the image `HEALTHCHECK` and the boot check's web requests send `X-Forwarded-Proto: https`; the boot check gains two checks (HTTPS -> HSTS; http -> redirect to https), now **21 checks**. Verified: the rebuilt web container reports `healthy` after ~15 s; the full boot check passes. The proxy behaviour itself is the frontend's to decide: thread **B-017**.
- **Also confirmed meanwhile:** the first successful `build`, `scan` and (at `b8e71a3`) `prove` runs - the ARM build, cosign signing, Trivy scan and the registry pull all work on real runs; the `verify · pull · release` job at `b8e71a3` failed before the sparse-checkout fix and has not run since.

### First deploy attempt on the server (2026-10-19/20): verification worked, the image pull was refused by the network
- **What worked on the real machine (run log):** the Update step (sparse fetch), cosign install, the registry login, **`cosign verify` of both signatures** (claims, transparency-log inclusion, certificate chain), then it stopped at `docker pull`: `dial tcp <registry-ip>:443: connect: connection refused` while fetching a registry token.
- **Measured on the server (it is on Wi-Fi):** 40 back-to-back connections: `ghcr.io` 20 % refused, `github.com` 10 %, `api.github.com` **70 %**, Docker Hub 0 %; the same endpoints **spaced 3 s apart: 30 of 30 succeeded**. So something on that network refuses bursts of new connections to GitHub's addresses; it is rate-dependent, not an outage. (Cause not identifiable from here: a firewall or the access point.)
- **Fix:** `retry <n> <command>` in `deploy/lib.sh` (waits 4 s, 8 s, 12 s ... after a failure; messages on stderr, never the arguments) around everything in `pull.sh` that leaves the machine - registry login, tag-to-digest lookup, `cosign verify` (3 tries; a genuine failure costs ~25 s extra and still fails closed), `docker pull` (5 tries) - and an equivalent `retry` inside the workflow's Update step for `git fetch`/`git checkout` (so the token never appears in a message), and `curl --retry` in `install-tools.sh`.
- **Verified:** helper unit-tested (recovers, silent on stdout, gives up, hides arguments); `pull.sh` against a local registry with a Docker shim that refuses the first two pulls -> succeeds, 4 pull calls; a verification that always fails -> 3 tries, exit 1, no candidate written (still fails closed); **on the real server six real `ghcr.io` pulls through the real helper: two needed a second attempt, all six succeeded.**
- **Residual risk (stated, not fixable in code):** the runner itself holds a connection to GitHub from this network, and the smoke test and the tunnel depend on the same uplink. A wired Ethernet connection (the machine is on Wi-Fi) would remove the cause; until then expect an occasional failed job that "Re-run failed jobs" clears.


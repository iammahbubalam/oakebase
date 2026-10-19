# Running Oakebase in production

One machine. `~/oakebase` on it holds **the deployment files of the commit that is running** (a sparse clone: `deploy/`, the Makefile and `.gitignore` - no application source) and this machine's own state. **The application is never built or run from source here**: GitHub builds the images, the machine pulls them. A push to `main` makes GitHub build, sign, scan and prove the images once; the GitHub runner on that machine then updates the clone, verifies and pulls exactly those images, and releases them. Containers on a private network: the **web app**, the **backend**, **PostgreSQL**, and a **Cloudflare Tunnel** container that dials out to Cloudflare and forwards to the web app. Nothing is opened or published on the machine; Cloudflare provides HTTPS, the redirect and HSTS. So the machine needs no public address and no open port (behind a home network, on a private VPN, on a shared host).

The backend runs its `prod` profile — no defaults, a missing setting stops the boot, API documentation off.

```
~/oakebase/                  the deployment files of the running commit (git sparse checkout; `git log -1` shows which)
  env/                       THE environment - gitignored, one set per machine, mode 600  (copied with `make sync-env`)
    backend.prod.env           the application's database role, JWT key and lifetimes, bootstrap admin, pool size
    web.prod.env               the web app's settings
    postgres.prod.env          the database ROOT (superuser) - never used by the application
    tunnel.prod.env            the public hostname and the tunnel token
  deploy/                    compose file, release.sh, pull.sh, backup.sh ...   (from the commit)
  deploy/.release/           what is running and what ran before (image digests) - this machine's state
  backups/                   database dumps (gitignored)
```

## What you need

- A Linux machine (2 CPU / 4 GB RAM is plenty for one business) with Docker and the compose plugin. **No open port and no public address**: the machine only needs to reach the internet.
- A **domain on Cloudflare** (a free account is enough) for the tunnel's public hostname (`erp.yourbusiness.com`). HTTPS is not optional: the browser only shares a phone's location (customer map pin) on a secure page, and sign-in cookies are secure-only; Cloudflare provides it.

## The environment (`env/`)

The `env/*.env` files are **not in the repository** (they hold secrets); each machine has its own set. Dev and production are separate files: `*.dev.env` for `make dev`, `*.prod.env` for production. On your dev machine the `backend.prod.env` and `web.prod.env` files also serve `make prod`, where everything runs directly on `localhost`. **That is fine for the server too**: the compose file sets everything that depends on the Docker topology (the database at `db:5432`, the backend at `backend:8080`, the allowed browser origin, one trusted proxy hop) and wins over those `localhost` values, so the same file works in both places (`deploy/ci-boot-check.sh` proves it on every release).

| file | what is in it | read by |
|---|---|---|
| `backend.prod.env` | `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` (the application's own role and database), `JWT_PRIVATE_KEY`, `JWT_*_TTL`, `BOOTSTRAP_ADMIN_*`, `DB_POOL_SIZE` | the backend (and the compose interpolation) |
| `web.prod.env` | `CSP_MODE` and the like | the web app |
| `postgres.prod.env` | `POSTGRES_ROOT_USER` (`postgres`), `POSTGRES_ROOT_PASSWORD` | the database container and the backup scripts only |
| `tunnel.prod.env` | `SITE_ADDRESS`, `TUNNEL_TOKEN` | the tunnel container; the release's smoke test |

**The database root and the application are different accounts.** The database container starts with the root (`postgres.prod.env`). The first time it starts on an empty volume, `deploy/postgres/init-app-role.sh` creates what the application connects as: a plain role (no superuser, no create-role, no create-database) that owns its own database — the same arrangement `make db-create` makes on a dev machine. The JWT key reaches only the backend container and the root password only the database container (checked on every release). To look inside the database: `make deploy-psql` (as the application) or `deploy/psql.sh root` (as the root, sparingly); the database publishes no port.

**Copy the production files to the server** from your dev machine: `make sync-env` (rsync over ssh; only the four `*.prod.env` files, never the dev files or `credentials.txt`; nothing on the server is deleted; `DEPLOY_HOST=prod DEPLOY_PATH=oakebase` to change the target). A changed value takes effect at the next release (a push, or `make release` on the server). Changing `POSTGRES_PASSWORD` later does **not** change the password inside an existing database (the role exists already): change it there too (`deploy/psql.sh root`).

## Releases by pipeline (push to `main`)

`git push` to `main` runs `.github/workflows/release.yml`. **Nothing is built on the production machine**: GitHub builds the images once and the machine runs exactly those. In order, each stage visible on the Actions page:

- **Gates** (GitHub, x86): backend, web, deploy kit, end-to-end. **They run side by side with Build, Scan and Prove** (nothing in those depends on the tests); only the Release waits for every one of them. Measured: end-to-end tests 12.7 min, ARM build 4.7 min, so a normal push takes about 17 minutes to go live instead of 25. To test a **deployment** without waiting for the tests (a first deploy, an emergency): Actions → release → Run workflow → tick **skip_gates**. It still builds, signs, scans, proves, verifies and releases (about 10-13 minutes), only from `main`, and only the owner can start it.
- **Build** (GitHub, native ARM): both images pushed to the container registry (`ghcr.io/agnoslimited/oakebase-core` and `-web`, private) with an SBOM, and a keyless **Sigstore signature** on each digest, made by this workflow (no signing key exists anywhere; GitHub's own identity token proves who signed).
- **Scan**: Trivy on the exact digests; any HIGH or CRITICAL vulnerability with a fix available fails the release (accepted exceptions: `.github/trivy.ignore`, each with a reason and an expiry).
- **Prove** (GitHub, ARM): `deploy/ci-boot-check.sh` starts those digests in a throw-away stack and checks the environment wiring, sign-in, the per-address rate limit, API docs off, headers, the root/application separation, backup and restore.
- **Release** (the GitHub runner on the production machine), four steps:

1. **Update** — fetches **only the deployment files** of that commit into `~/oakebase`: a sparse, blob-less git fetch, so `core/`, `web/` and `docs/` are not written to the folder and not even downloaded into `.git` (checked: 17 files, a 600 KB `.git`). It uses the run's own short-lived token, so nothing is stored on the machine, and it never touches `env/`, `backups/` or `deploy/.release/`.
2. **Verify and pull** — `deploy/pull.sh`: `cosign verify` checks that each image's signature was made by **this repository's `release.yml`, on `main`, for this exact commit**, and covers exactly that digest; only then are they pulled, **by digest**. The signature is recorded in Sigstore's public transparency log (it shows the repository name and commit, never any content). **Fails closed**: an unverified, foreign or tag-only image is never pulled and never started. The registry credential lives in a private Docker config that is deleted when the step ends.
3. **Release** — `deploy/release.sh`: **back up → start the new images → smoke-test the public address from outside → if anything fails, start the previous ones again.**
4. If anything failed, a last step puts `~/oakebase` back on the commit that is still running, so the folder always shows what is deployed.

Afterwards a tiny job tags the commit `prod/<date>-<time>` (the only step that can write to the repository).

A rollback restores the previous *code* (the previous digests). Migrations run by themselves when the backend starts, are forward-only and additive (`docs/core/MIGRATIONS.md`), so the previous code runs on the newer schema. If a migration itself is the problem, restore the dump the release took first (below).

**By hand**, on the server (when GitHub itself is unavailable; otherwise use Actions → release → Run workflow): `GH_TOKEN=<a token that can read packages> make release COMMIT=<full sha>` (= `deploy/deploy.sh`: verify and pull the images of that commit, prove them, release). The folder's deployment files are those of the last release: if the compose file or the scripts changed in the commit you want, update the folder first with the three git commands of the workflow's Update step. It works for any past commit whose images are still in the registry: **that is how you go back to an older release**. The state is in `deploy/.release/` (`current.env`, `previous.env`: the commit and the image digests).

### One-time setup of a machine (no `sudo` needed)

1. **Env files**: on your dev machine have `env/backend.prod.env`, `env/web.prod.env`, `env/postgres.prod.env` and `env/tunnel.prod.env` (`make jwt-keygen` prints a signing-key line), then `make sync-env`.
2. **Cloudflare**: Zero Trust → Networks → Tunnels → create a tunnel for Oakebase → its token goes in `tunnel.prod.env` as `TUNNEL_TOKEN` (edit the file yourself; never paste a token into a chat or a ticket; rotate it from the tunnel's settings if it leaks). Add a **public hostname** `erp.yourdomain` → service `http://web:3000`, and put the same hostname in `SITE_ADDRESS`. For the zone turn on **Always Use HTTPS** and **HSTS** (the smoke test checks both from outside, so a forgotten toggle fails the release). Use a tunnel of its own, not one that serves something else.
3. **The runner**: GitHub → the repository → Settings → Actions → Runners → New self-hosted runner (Linux, the machine's architecture). Follow its download and `./config.sh` commands in `~/oakebase-runner`, add the label **`oakebase-prod`**, and run it as a *user* service so it survives logout and reboot (`systemctl --user`; the account needs `loginctl enable-linger`; check with `loginctl show-user $USER | grep Linger`). The runner's account must be in the `docker` group, which is root-equivalent on that machine: keep the repository private and never let pull requests reach this runner (`release.yml` is triggered only by pushes to `main`).
4. GitHub → Settings → Environments → `production` (optional: add yourself as a required reviewer for an approve button before each release).
5. `deploy/install-tools.sh` (the workflow runs it for you) puts `cosign`, pinned and checksum-verified, in `~/.local/bin`: no sudo.
6. First release: push to `main`, or Actions → release → Run workflow. Nothing is running yet, so there is no backup to take; from then on every release takes one.

**Rehearse a failure once** before relying on the rollback: push a commit that makes the backend fail to start, watch the job go red and the site keep serving the previous build, then revert it.

## If a release fails with "connection refused" to ghcr.io or github.com

Measured on the server (on Wi-Fi): bursts of new connections to GitHub's addresses are refused 20-70 % of the time, none when spaced out. The scripts retry (`retry` in `deploy/lib.sh`: 4 s, 8 s, 12 s ...), so most of it is absorbed. If a job still fails on a network error, **Re-run failed jobs** is safe: the release is idempotent (a failed run changes nothing that is running). A wired connection removes the cause.

## Sign in the first time

Sign in with `BOOTSTRAP_ADMIN_USERNAME` / `BOOTSTRAP_ADMIN_PASSWORD` from `backend.prod.env`, then **change that password** (Users → your user → Reset password). The administrator is created only when the database is empty.

## Backups

- `deploy/backup.sh` (or `make deploy-backup`) writes `backups/oakebase-<time>.sql.gz`, refuses an empty or broken dump, and keeps 14 days (`KEEP_DAYS`). Every release takes one first.
- **Run it every night** — `crontab -e`: `30 2 * * * cd ~/oakebase && deploy/backup.sh >> backups/backup.log 2>&1`.
- **Copy the dumps off the machine** (another server, a cloud bucket, a second disk). A backup on the machine that burns is not a backup. Dumps contain every customer and every amount: store them as carefully as the database. Without `sudo`, install `rclone` for your user and add a line after the nightly backup, e.g. `rclone copy ~/oakebase/backups remote:oakebase-backups`.
- **A backup nobody restored is a hope.** Run `deploy/restore-check.sh` (or `make deploy-restore-check`) after setting backups up and then monthly: it loads the newest dump into a throw-away database **as the application's role** (so it also proves that role can restore it), checks that the books balance (debits = credits), and drops it. It never touches the live database.

## Restore (disaster)

The dump has no owners (`--no-owner`), so it must be loaded **as the application's role** to be owned by it. `$APP` is `POSTGRES_USER` and `$DB` is `POSTGRES_DB` from `backend.prod.env`, `$ROOT` is `POSTGRES_ROOT_USER`:

```bash
cd ~/oakebase/deploy && . ./lib.sh                                    # gives you the dc function with the right env files
dc stop web backend
dc exec -T db psql -U "$ROOT" -d postgres -c "DROP DATABASE IF EXISTS $DB WITH (FORCE)" -c "CREATE DATABASE $DB OWNER $APP"
gunzip -c ../backups/oakebase-<time>.sql.gz | dc exec -T db psql -v ON_ERROR_STOP=1 -U "$APP" -d "$DB"
dc start backend web
./smoke.sh https://erp.yourbusiness.com
```

Everything entered after the backup is lost: that is the whole cost of a nightly schedule. If that is too much, run the backup more often.

## Watching it

- **Is it up?** Point an uptime monitor (UptimeRobot, Better Stack, a cron + curl) at `https://erp.yourbusiness.com/login` every minute. It answers 200 when the web app and its server are alive. The backend's own health is on the private network: `cd ~/oakebase/deploy && . ./lib.sh && dc ps` shows each container's health.
- **Logs.** `cd ~/oakebase/deploy && . ./lib.sh && dc logs -f --tail 200 backend web`. Every line carries a correlation id; a person who sees "Something went wrong" can read you the reference on screen — `grep` it in the backend log. Browser errors reach the web log as `client_error` events; set `docker` log rotation (`/etc/docker/daemon.json`: `{"log-driver":"json-file","log-opts":{"max-size":"20m","max-file":"5"}}`).
- **Disk.** Watch free space: the database, the dumps and the kept builds grow. `docker system df`, `df -h`. Only the running and the previous release's images are kept on the machine (older ones are pulled again if ever needed).
- **Security fixes.** The backend's CI scans dependencies weekly (core plan 34); update when it opens a pull request. Base images are refreshed by every build in GitHub, and Dependabot proposes updates to the pinned ones.

## Load

`make load` (backend; see `docs/core/PERFORMANCE.md` for the baseline and what it means) measures throughput and latency of the main flows against a throw-away stack. Run it after any change to a hot path (quick sale, delivery, posting).

## Go-live data

See `scripts/import/README.md`: checks your sheets first, loads units, products with prices, customers, suppliers and opening stock through the public API, and is safe to run twice. **Rehearse on a restored copy** (`restore-check.sh` shows how to make one), then run it for real once.

## Not in this setup (decide when you need it)

A second machine or a hot standby; a managed database; a tile server of your own for the map (OpenStreetMap's public tiles suit a few field users — see ADR-044); email/SMS.

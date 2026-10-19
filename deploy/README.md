# Running Oakebase in production

One machine, containers on a private network (`docker-compose.yml`): the **web app**, the **backend**, **PostgreSQL**, and ONE door from the outside, chosen with `COMPOSE_PROFILES` in `deploy/.env`:

- **`tunnel`** — a **Cloudflare Tunnel** container dials out to Cloudflare and forwards to the web app. Nothing is opened or published on the machine; Cloudflare provides HTTPS, the redirect and HSTS. For a machine without a public address (behind a home network, on a private VPN, on a shared host). **This is the setup in use** — see "Releases by pipeline" below.
- **`caddy`** — Caddy listens on ports 80 and 443 and gets its own certificate. For a machine with a public address (the "First deploy" below).

The backend runs its `prod` profile — no defaults, a missing setting stops the boot, API documentation off.

## What you need

- A Linux machine (2 CPU / 4 GB RAM is plenty for one business), Docker with the compose plugin, ports **80 and 443** open to the internet.
- A **domain name** pointing at the machine (`erp.yourbusiness.com`). HTTPS is not optional: the browser only shares a phone's location (customer map pin) on a secure page, and sign-in cookies are secure-only.

## Releases by pipeline (push to `main`) — the Cloudflare Tunnel setup

`git push` to `main` runs `.github/workflows/release.yml`: the four gates (backend, web, deploy kit, end-to-end) on GitHub's runners, then a job on **this machine**, through a self-hosted runner that only dials out to GitHub (so the machine needs no public address, and GitHub needs no key into it). That job builds both images natively (tag = the commit), starts them in a throw-away project to prove them (`deploy/ci-boot-check.sh`), and then runs `deploy/release.sh`: **back up → start the new build → smoke-test the public address from outside → if anything fails, start the previous build again.** Nothing secret is in GitHub; everything secret is in `~/oakebase/deploy/.env` on the machine, which the pipeline never touches. A rollback restores the previous *code*; a migration is forward-only and additive (`docs/core/MIGRATIONS.md`), so the previous code runs on the newer schema. If a migration itself is the problem, restore the dump the release took first (below).

**One-time setup on the machine** (no `sudo` needed):

1. `mkdir -p ~/oakebase/deploy && cp deploy/.env.example ~/oakebase/deploy/.env && chmod 600 ~/oakebase/deploy/.env`, then fill in every value (`make jwt-keygen` prints the signing-key line). `COMPOSE_PROFILES=tunnel`.
2. **Cloudflare**: Zero Trust → Networks → Tunnels → create a tunnel for Oakebase → copy its token into `TUNNEL_TOKEN=` in that file (edit the file yourself; never paste the token into a chat or a ticket). Add a **public hostname** `erp.yourdomain` → service `http://web:3000`, and put the same hostname in `SITE_ADDRESS=`. For the zone turn on **Always Use HTTPS** and **HSTS** (the smoke test checks both from outside, so a forgotten toggle fails the release). Use a tunnel of its own, not one that serves something else.
3. **The runner**: GitHub → the repository → Settings → Actions → Runners → New self-hosted runner (Linux, the machine's architecture). Follow its download and `./config.sh` commands in `~/oakebase-runner`, add the label **`oakebase-prod`**, and run it as a *user* service so it survives logout and reboot: `systemctl --user` (the account needs `loginctl enable-linger`; check with `loginctl show-user $USER | grep Linger`). The runner's account must be in the `docker` group, which is root-equivalent on that machine: keep the repository private and never let pull requests reach this runner (`release.yml` is triggered only by pushes to `main`).
4. GitHub → Settings → Environments → create `production` (optional: add yourself as a required reviewer for an approve button before each release).
5. First release: push to `main`, or Actions → release → Run workflow. For the very first one, nothing is running yet, so there is no backup to take; from then on every release takes one.

**Rehearse a failure once** (before relying on the rollback): push a commit that makes the backend fail to start, watch the job go red and the site keep serving the previous build, then revert it.

**Off-site copy of the backups.** The machine's disk is the only copy until you add another: install `rclone` for your user (no root needed), configure a cloud bucket or a second disk, and add a line after the nightly backup in cron, e.g. `rclone copy ~/oakebase/deploy/backups remote:oakebase-backups`.

## First deploy (a machine with a public address and the `caddy` door)

```bash
git clone <your repository> oakebase && cd oakebase
cp deploy/.env.example deploy/.env       # fill in every value — comments inside
make jwt-keygen                          # prints the signing key line for JWT_PRIVATE_KEY
docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d --build
deploy/smoke.sh https://erp.yourbusiness.com
```

Sign in with `BOOTSTRAP_ADMIN_USERNAME` / `BOOTSTRAP_ADMIN_PASSWORD`, then **change that password** (Users → your user → Reset password). The database schema is created by the backend on first start (Flyway). `deploy/.env` holds secrets and is never committed (`.gitignore`).

## Update (the normal release)

```bash
git pull
deploy/backup.sh                         # a backup right before changing anything
docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d --build
deploy/smoke.sh https://erp.yourbusiness.com
```

Migrations are **forward-only** since launch (`docs/core/MIGRATIONS.md`): an update may add tables or columns, never edit an applied one.

## Roll back

The code rolls back by checking out the previous version and running the same `up -d --build`. A **database** change is not rolled back by code: if the update included a migration and something is wrong, restore the backup taken just before it (below) — that is why the backup comes first.

## Backups

- `deploy/backup.sh` writes `deploy/backups/oakebase-<time>.sql.gz`, refuses an empty or broken dump, and keeps 14 days (`KEEP_DAYS`).
- **Run it every night** — `crontab -e`: `30 2 * * * cd /path/to/oakebase && deploy/backup.sh >> deploy/backups/backup.log 2>&1`.
- **Copy the dumps off the machine** (another server, a cloud bucket, a USB disk you keep elsewhere). A backup on the machine that burns is not a backup. Dumps contain every customer and every amount: store them as carefully as the database.
- **A backup nobody restored is a hope.** Run `deploy/restore-check.sh` after setting backups up and then monthly: it loads the newest dump into a throwaway database, checks that the books balance (debits = credits), and drops it. It never touches the live database.

## Restore (disaster)

```bash
docker compose -f deploy/docker-compose.yml --env-file deploy/.env stop web backend
docker compose -f deploy/docker-compose.yml --env-file deploy/.env exec -T db sh -c \
  'psql -U "$POSTGRES_USER" -d postgres -c "DROP DATABASE IF EXISTS oakebase WITH (FORCE)" -c "CREATE DATABASE oakebase"'
gunzip -c deploy/backups/oakebase-<time>.sql.gz | docker compose -f deploy/docker-compose.yml --env-file deploy/.env exec -T db \
  sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d oakebase'
docker compose -f deploy/docker-compose.yml --env-file deploy/.env start backend web
deploy/smoke.sh https://erp.yourbusiness.com
```

Everything entered after the backup is lost: that is the whole cost of a nightly schedule. If that is too much, run the backup more often.

## Watching it

- **Is it up?** Point an uptime monitor (UptimeRobot, Better Stack, a cron + curl) at `https://erp.yourbusiness.com/login` every minute. It answers 200 when the web app and its server are alive. The backend's own health (`/actuator/health`) is on the private network; check it with `docker compose … exec backend wget -qO- http://127.0.0.1:8080/actuator/health`.
- **Logs.** `docker compose -f deploy/docker-compose.yml --env-file deploy/.env logs -f --tail 200 backend web`. Every line carries a correlation id; a person who sees "Something went wrong" can read you the reference on screen — `grep` it in the backend log. Browser errors reach the web log as `client_error` events (with the page and the reference); set `docker` log rotation (`/etc/docker/daemon.json`: `{"log-driver":"json-file","log-opts":{"max-size":"20m","max-file":"5"}}`).
- **Disk.** Watch free space: the database and the dumps grow. `docker system df`, `df -h`.
- **Security fixes.** The backend's CI scans dependencies weekly (core plan 34); update when it opens a pull request. `docker compose … pull && up -d --build` also refreshes the Postgres, Caddy and Node base images.

## Load

`make load` (backend; see `docs/core/PERFORMANCE.md` for the baseline and what it means) measures throughput and latency of the main flows against a running backend. Run it on a copy of the data before the first busy day and after any change to a hot path (quick sale, delivery, posting). The web app does no heavy work of its own; its pages are rendered per request and budgeted (`pnpm budget`).

## Go-live data

See `scripts/import/README.md`: checks your sheets first, loads units, products with prices, customers, suppliers and opening stock through the public API, and is safe to run twice. **Rehearse on a restored copy** (`restore-check.sh` shows how to make one), then run it for real once.

## Not in this setup (decide when you need it)

A second machine or a hot standby; a managed database; a tile server of your own for the map (OpenStreetMap's public tiles suit a few field users — see ADR-044); email/SMS. None is needed for one business on one machine.

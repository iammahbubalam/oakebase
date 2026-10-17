# Running Oakebase in production

One machine, four containers (`docker-compose.yml`): **Caddy** (the only thing reachable from outside, HTTPS by itself), the **web app**, the **backend**, **PostgreSQL**. The backend runs its `prod` profile — no defaults, a missing setting stops the boot, API documentation off.

## What you need

- A Linux machine (2 CPU / 4 GB RAM is plenty for one business), Docker with the compose plugin, ports **80 and 443** open to the internet.
- A **domain name** pointing at the machine (`erp.yourbusiness.com`). HTTPS is not optional: the browser only shares a phone's location (customer map pin) on a secure page, and sign-in cookies are secure-only.

## First deploy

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

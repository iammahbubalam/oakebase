# Plan 36 - the server is one folder: a clone of the repo, its `env/` files, and a script that pulls, builds and starts

> **Superseded in part by plan 37 (2026-10-19):** the Build step on the server is replaced by pulling a verified image by digest; the clone, `env/`, the Postgres root and the release/rollback stay.

Status: **approved by the owner 2026-10-19 ("ok", with his own decisions below) and BUILT the same day; the first real release waits for his push and the Cloudflare public hostname.** > **Decisions the owner made while it was built, and what differed from the proposal (each tested):**
> 1. **The env files come from his dev machine's `env/` folder and are pushed with `make sync-env`** (rsync over ssh; only the four `*.prod.env` files; never the dev files or `credentials.txt`; nothing deleted on the server). So there is **no `init-env.sh`**; question 2 (fresh secrets on the server) is answered the other way, knowingly: the server uses the secrets in his production files.
> 2. **The Postgres root is its own env file, `env/postgres.prod.env`** (`POSTGRES_ROOT_USER`, `POSTGRES_ROOT_PASSWORD`), separate from the application's role in `backend.prod.env`, the way his dev machine already separates the root `.env` from `make db-create`. The database container starts with the root; `deploy/postgres/init-app-role.sh` creates, once, on an empty volume, a plain non-superuser role that owns the application's database. **Before this the application would have run as the superuser** (the official image's `POSTGRES_USER`). Proven by the boot check: migrations `V1`-`V19` run as that role (no CI job had ever shown this: Testcontainers uses a superuser), the role is not a superuser and owns its database, the root password reaches only the database container and the JWT key only the backend. Backup and restore now run as the root / the application role respectively (a dump loaded as the application's role is owned by it).
> 3. **A fourth file, `tunnel.prod.env`** (`SITE_ADDRESS`, `TUNNEL_TOKEN`), and `deploy/lib.sh` as the one place that says where the env lives and how compose is called; `ENV_DIR` replaces `ENV_FILE`.
> 4. **The folder always shows what runs:** a last workflow step (`if: failure()`) puts `~/oakebase` back on the commit still running (`deploy/.deployed`) after a failed release.
> 5. **Facts checked while building:** compose `environment:` overrides `env_file:` (so his `localhost` files work unchanged on the server - `ci-boot-check.sh` writes dev-style files and proves the overrides); several `--env-file` flags and an interpolated `env_file` path work (Compose 5.x here and on the server); the workflow's Update step (fetch one commit by SHA with a short-lived token, force-checkout, `git clean -fd`) keeps `env/` and `backups/`, removes strays and stores no token (tested against the real repository); the tunnel container's health check passes on the server's ARM64 with the real token.
> 6. **A bug the first real run found in the previous layout** (not in this one): the pushed pipeline's Release step failed on a `COMPOSE_PROFILES` check I had made stale - nothing was deployed; this plan removes that mechanism altogether. The same run proved, on the server: the ARM64 images build, and the boot check passes.
> 7. The `deploy-checks` workflow lost three steps that used the retired `deploy/.env` (the compose-file check, the web image build, the backup/restore) - all three are proven, more completely, by `prod-boot`.

Origin: the owner found plan 35's layout too indirect (a runner workspace that builds, a second copy of the scripts rsynced into `~/oakebase/deploy`, and a separate `deploy/.env`) and asked for the simple version: **in the `oakebase` folder the runner pulls the branch, builds and starts; the environments come from the `env/` folder, dev and prod separate.**

Plan 35 stays in force for everything else: the four gates, the production boot check, the tunnel as the only door, backup before release, the smoke test, the rollback. **This plan replaces only plan 35's file layout on the server and how the code reaches it.**

## 1. The picture

```
 git push main
      |
      v
 GitHub: the four gates (hosted runners)           unchanged
      |  all green
      v
 the GitHub runner on prod (the CI/CD agent) runs the job's steps - each one visible in the Actions page:
   1. Update    git fetch <this commit> -> git reset --hard -> git clean -fd     (env/ and backups/ are ignored: untouched)
   2. Build     docker compose build backend web                                   (images tagged with the commit)
   3. Prove     deploy/ci-boot-check.sh                                            (throw-away stack: sign-in, rate limit, docs off, backup+restore)
   4. Release   deploy/release.sh      backup -> start -> smoke test -> (failure: the previous build is started again)
```

The workflow IS the pipeline; the scripts are only the commands its steps run (so the same steps work by hand: `cd ~/oakebase && git pull && make release`, which is steps 2-4 in a row).

`~/oakebase` is **an ordinary clone of the repository** on the machine, and the only place anything lives:

```
~/oakebase/                 the repo, at the deployed commit (git pull would do the same by hand)
  env/                      THE environments - gitignored, per machine, mode 600
    backend.prod.env          database and backend settings and secrets
    web.prod.env              web app settings
    tunnel.prod.env           SITE_ADDRESS and TUNNEL_TOKEN (the only door in)
  deploy/                   compose file, release.sh, backup.sh, smoke.sh ... (part of the clone)
  backups/                  database dumps (gitignored)
```

No second copy of the scripts, no `deploy/.env`, no runner workspace involved in the build. A manual release is the same thing a person would type: `cd ~/oakebase && git pull && deploy/release.sh`.

## 2. Dev and prod stay separate - what that means

| | dev machine (`make dev`, `make prod`) | the server (this plan) |
|---|---|---|
| how it runs | plain processes on the machine, one local postgres | Docker containers: db, backend, web, tunnel |
| env files | `env/backend.dev.env`, `env/web.dev.env`, `env/backend.prod.env`, `env/web.prod.env` (addresses are `localhost`) | `env/backend.prod.env`, `env/web.prod.env`, `env/tunnel.prod.env` only |
| secrets | its own | its **own, generated on the server** - never the dev machine's |

Same file names on both machines, different content, because `env/*.env` is gitignored: an env file belongs to the machine it is on. The docker topology (database at `db:5432`, backend at `backend:8080`, CORS origin = the public hostname, one trusted proxy hop) is **set by the compose file**, which overrides the few `localhost` values a file may carry, so a server env file holds only secrets and tunables: database name/user/password, JWT key and lifetimes, bootstrap admin, pool size, CSP mode, the tunnel token and hostname.

## 3. Changes (by file)

| File | Change |
|---|---|
| `deploy/docker-compose.yml` | `backend` reads `env/backend.prod.env`, `web` reads `env/web.prod.env` (`env_file`), the compose values for the topology override them; `db` and `cloudflared` get only the few variables they need (the JWT key never reaches the database container). The three files are also the interpolation source. |
| `deploy/lib.sh` (new) | one `dc()` that every script shares: `docker compose -f deploy/docker-compose.yml` with the three env files from `ENV_DIR` (default `<repo>/env`). Replaces the `ENV_FILE` variable in `backup.sh`, `restore-check.sh`, `release.sh`, `ci-boot-check.sh`. |
| `deploy/release.sh` | keeps doing exactly backup -> start -> smoke -> rollback; `TAG` defaults to the checked-out commit (`git rev-parse HEAD`). Build and prove are separate workflow steps, not hidden inside it. |
| `Makefile` | `make release` = build, prove, `deploy/release.sh` in a row, for a release by hand. |
| `deploy/postgres/init-app-role.sh`, `deploy/psql.sh`, `deploy/build.sh`, `deploy/deploy.sh` (new) | first-start script for the application's database role; a psql shell as the application or as the root; the Build step; build+prove+release by hand. |
| `.github/workflows/release.yml` | the `release` job becomes the four visible steps above (Update with the run's own short-lived token, Build, Prove, Release); no `actions/checkout` of the code, no rsync of scripts. |
| `deploy/ci-boot-check.sh` | uses `ENV_DIR` pointing at a temp directory with throw-away files (same checks). |
| `deploy/.env.example` | removed; `deploy/README.md` rewritten for the new layout (one-time setup, manual release, restore). |
| `.gitignore` | `deploy/.env` / `deploy/backups/` lines replaced by `/backups/` and `deploy/.deployed` (`env/*.env` is already ignored). |
| plan 35, PROGRESS | note that the layout is superseded. |

Access to GitHub for the fetch: the job passes `${{ github.token }}` (valid for that run only) to `git -c http.extraheader=...`; **no key or token is stored on the machine**, and the repository stays private.

## 4. Moving the machine from the current layout (with you, over `ssh prod`)

1. Initialise `~/oakebase` as a clone in place (`git init`, `remote add`, fetch main) - the `env/`-less folder and `deploy/.env` already there are kept aside, not deleted.
2. `make sync-env` from the dev machine puts the four production env files in `~/oakebase/env/`; the old `deploy/.env` is shredded. (Done 2026-10-19.)
3. The runner service is unchanged; the old `~/oakebase-runner/_work` content is simply no longer used.
4. `~/oakebase-build` (not mine, 3 MB, stale) is yours to delete.

## 5. Tests and how you verify it

- **Local rehearsal (as before, now with the new layout):** first release, a deliberately broken release that must roll back, a good release, a refusal without the tunnel token - against a temp `ENV_DIR`, throw-away project name, no host ports.
- `ci-boot-check.sh` green; actionlint clean; `compose config` shows no published ports and the JWT key only in the backend's environment.
- On the machine: `deploy/init-env.sh` twice (second run changes nothing); a manual `deploy/release.sh` dry run is the first real release, so I do it only with your push or your word.
- By hand after the first release: `ssh prod 'cd ~/oakebase && git log -1 --oneline && docker compose -p oakebase-prod ps'` shows the pushed commit and healthy containers; the site loads at `https://erp.example.com/login`.

## 6. Out of scope

Moving data from your dev machine's local prod database (see question 1); a rollback command for a past release (`.deployed` keeps the previous build; a general "go back to commit X" is a follow-up); changing how `make dev` / `make prod` work on your dev machine.

## 7. Open questions (defaults apply on "go")

1. **Do you want any data from the local prod database (the one `make prod` uses on your dev machine) on the server?** *Default: no - start empty, load the business's data with the go-live importer (`scripts/import/`).* If yes, it is a dump and restore into the server's database, and it needs its own go because it overwrites the empty one.
2. **Fresh secrets on the server (database password, signing key, admin password) rather than the dev machine's prod ones?** *Default: fresh, generated on the server.* Sharing them would mean one leak exposes both environments.
3. Your message ended at "i w" - if there was something more, tell me before I start.

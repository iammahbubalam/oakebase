# Oakebase web

The browser app for Oakebase. A Next.js 16 server sits between the browser and the Spring backend
(`../core`): it renders pages on the server, keeps the session in httpOnly cookies, and forwards the
browser's API calls through one proxy route. The backend decides everything; this app shows it.

## Prerequisites

- **Node 24** or newer
- **pnpm** through corepack: `corepack enable` (the version is pinned in `package.json`)
- **The backend running on a throwaway database.** Never point the web app at a database whose data
  you care about — you will sign in, click and create things while developing.

## Run it

```bash
# 1. Backend, from the repository root (once: `make env` creates .env, `make jwt-keygen` prints
#    the JWT_PRIVATE_KEY line to paste into it)
make up                                                    # Postgres in Docker
docker exec oakebase-postgres psql -U oakebase -c "CREATE DATABASE oakebase_web;"
POSTGRES_DB=oakebase_web BOOTSTRAP_ADMIN_PASSWORD=<choose one> make run
DEMO_ADMIN_PASSWORD=<the same> make demo                   # optional: a demo company to click through

# 2. Web app, from web/
cp .env.example .env.local                                 # OAKEBASE_API_URL, nothing else
pnpm install
pnpm dev -p 3001                                            # http://localhost:3001 (or: make dev, from the repo root)
```

Sign in as `admin` with the password you chose. `.env.local` is git-ignored and holds no secret; no
secret belongs in any committed file.

## Commands

| Command                                            | What it does                                                                                                                                                              |
| -------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `pnpm dev` / `pnpm build` / `pnpm start`           | develop / production build / run the build                                                                                                                                |
| `pnpm check`                                       | everything below that CI will run: lint, lint fixtures, generator self-test, typecheck, unit tests, format, API drift, inventory drift — run before calling anything done |
| `pnpm lint`                                        | ESLint, including the architecture rules (`eslint.config.mjs`, `eslint/oakebase-plugin.mjs`)                                                                              |
| `pnpm lint:fixtures`                               | proves every architecture rule still fires                                                                                                                                |
| `pnpm test`                                        | unit and component tests (Vitest), next to the code they test                                                                                                             |
| `pnpm format`                                      | Prettier                                                                                                                                                                  |
| `pnpm gen:api`                                     | regenerate `src/generated/` from a running backend (`OAKEBASE_API_URL`, default `:8080`); commit the result                                                               |
| `pnpm api:inventory`                               | regenerate the endpoint tables in `docs/web/architecture/api-inventory.md`                                                                                                |
| `pnpm new:object <area>/<object> --view <XxxView>` | start a new screen in the standard shape (see below)                                                                                                                      |

## End-to-end tests

Playwright drives a real browser through the real proxy, cookies and backend (rule L3 — never
mocks). Each run creates its own organization, unit and products with unique codes, so runs never
depend on seed data or on each other.

```bash
# backend on a throwaway database + pnpm dev, as in "Run it"; then, once per machine:
pnpm exec playwright install chromium
OAKEBASE_E2E_PASSWORD=<the bootstrap admin password you chose> pnpm e2e
# or, if you keep it in the git-ignored file the agent uses:
OAKEBASE_E2E_PASSWORD=$(cat e2e/.auth/throwaway-admin.pw) pnpm e2e
```

`OAKEBASE_E2E_BASE_URL` (default `http://localhost:3001`) and `OAKEBASE_E2E_USERNAME` (default
`admin`) are optional. A failed run leaves a trace and a screenshot in `e2e/.results/` and a report
in `e2e/.report/` (`pnpm exec playwright show-report e2e/.report`). Signed-in state is saved to
`e2e/.auth/` — git-ignored, never commit it.

## Adding a screen

1. `pnpm new:object catalog/categories --view CategoryView` (`--dry-run` to preview first)
2. `mappers.ts`: the columns the screen shows, with a test line for each
3. The area's `manifest.ts`: add the menu entry, or set `ready: true` on the existing one
4. `pnpm check`, then open the page in the browser

Details: `docs/web/architecture/folder-structure.md` → "Adding a screen".

## Where things are

|                                 |                                                            |
| ------------------------------- | ---------------------------------------------------------- |
| What to work on next            | `docs/web/PROGRESS.md`, `docs/web/tasks/master-tracker.md` |
| The rules                       | `docs/web/architecture/rules.md`                           |
| Where code goes                 | `docs/web/architecture/folder-structure.md`                |
| How data moves                  | `docs/web/architecture/data-flow.md`                       |
| Why things are the way they are | `docs/web/decisions.md`                                    |
| Every backend endpoint          | `docs/web/architecture/api-inventory.md`                   |

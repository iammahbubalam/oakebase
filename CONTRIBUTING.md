# Contributing to Oakebase

Thank you for helping. This page tells you how to set up, what the project expects from a change, and
how a change gets merged. Small fixes need nothing more than a pull request. Larger changes start with
a conversation.

## Before you start

1. **Sign the CLA once.** Every contributor signs the [Contributor License Agreement](CLA.md) on their
   first pull request, by posting the comment it asks for. You keep the copyright of your work; the
   agreement gives the project the licence it needs to ship and maintain it.
2. **Read the code of conduct.** [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) applies everywhere in the project.
3. **Security problems are not issues.** Report them privately, as [SECURITY.md](SECURITY.md) describes.

## Set up

You need JDK 25, Docker with Compose, Node.js 24 and pnpm (`corepack enable`).

```bash
make doctor                               # checks the toolchain
(cd web && corepack enable && pnpm install)
make env-init                             # local env files with generated secrets (git-ignored)
make dev                                  # PostgreSQL + backend :8080 + web :3001
make credentials                          # the login for the web app
```

`make help` lists every command. Never point a development setup at a database whose data you care about.

## Run the tests

| Command | What it runs | Needs Docker |
|---|---|---|
| `make test` | Backend unit and architecture tests | no |
| `make boundary` | Only the module boundary rules | no |
| `make it` | Backend integration tests against real PostgreSQL | yes |
| `make verify` | All backend tests (what CI runs) | yes |
| `cd web && pnpm check` | Web lint, types, unit tests, formatting, API contract | no |
| `cd web && pnpm e2e` | Web end-to-end tests (Playwright) | backend running |

A pull request is ready when `make verify` and `pnpm check` (for web changes) pass locally.

## How the code is organised

Read these before changing backend code:

- [docs/core/architecture/03-implementation-guide.md](docs/core/architecture/03-implementation-guide.md):
  §1 the package structure, §2 how modules connect, §5 the order of work, **§6 the traps** (each one a
  real defect that once passed every test).
- [docs/core/architecture/02-architecture-specification.md](docs/core/architecture/02-architecture-specification.md):
  the authority on design detail.
- [CLAUDE.md](CLAUDE.md), section "Non-negotiable rules": the 21 rules every change must keep.

For web changes, start at [docs/web/HANDBOOK.md](docs/web/HANDBOOK.md).

### The rules you will most often meet

- A module imports another module's `api/` package and nothing else; the boundary test fails the build otherwise.
- `@Transactional` only in `internal/service`. One command = one service method = one transaction.
- Money is `BigDecimal` / `NUMERIC(19,4)`, quantity `NUMERIC(19,6)`. Never `double` or `float`.
- A balance is never a field on master data. Ledgers are append-only; corrections are reversing entries.
- Controllers never expose entities; request and response bodies are records.
- Authorization checks permission **and** scope in the application service. An out-of-scope record answers 404.
- Every state-changing endpoint is safe to retry (`Idempotency-Key`, `If-Match`).
- A new failure is a new `ErrorCode` constant on the one `DomainException`, never a new exception class.
- Tests use Testcontainers and real PostgreSQL. No H2.

### Database changes

All schema changes go through Flyway. **Applied migrations are frozen**: `MigrationFreezeTest` fails the
build if one is edited or removed. A change is always a **new** `V<next number>__<what>.sql` file,
additive first (a new nullable column, a new table, an index built `CONCURRENTLY`), one concern per
file. The checklist is in [docs/core/MIGRATIONS.md](docs/core/MIGRATIONS.md).

### Generated files

If you add or change an error code, a permission or a setting, regenerate the catalogs in
`docs/core/api/` with `cd core && ./mvnw verify -Ddocs.write=true` and commit them; CI checks they are
up to date. If you change the API, regenerate the web client with `cd web && pnpm gen:api`.

## Making a change

**Small changes** (a bug fix, a typo, a missing test): open a pull request directly.

**Larger changes** (a new feature, a new module, a change to a table or to the API):

1. Open an issue that describes the problem first, so nobody builds something that cannot be merged.
2. If the change spans more than one file, write a short plan in `docs/core/plans/NN-<name>.md`: goal,
   in and out of scope, schema, API and error codes, files, tests, and how a reviewer checks it by hand.
   The existing plans show the shape.
3. Build it as **one vertical slice per pull request**: migration, aggregate, service, controller and tests together.

Some things are deliberately out of scope for now (see "Do not" in [CLAUDE.md](CLAUDE.md)): for
example multi-tenancy, a message broker, a workflow engine, or a modularity framework. A pull request
that adds one will be declined however well it is built.

## Commits and pull requests

- Commit messages follow the existing style: `type(module): what changed`, for example
  `fix(inventory): refuse a transfer to an archived location`. Types: `feat`, `fix`, `test`, `docs`,
  `refactor`, `build`, `ci`, `chore`.
- Keep a pull request to one concern. Say what changed, why, and how a reviewer can verify it by hand
  (a `curl` call or an SQL query is better than "run the tests").
- Never commit a secret. `env/*.env` and `.env` are git-ignored for that reason.

## AI-assisted contributions

You may use AI tools. You are responsible for every line you submit: you must understand it, have
tested it, and have the right to contribute it under the CLA. Say in the pull request if a substantial
part was generated.

## Licence

By contributing you agree that your contribution is licensed under the [Apache License 2.0](LICENSE)
and under the terms of the [CLA](CLA.md).

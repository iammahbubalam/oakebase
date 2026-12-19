# Oakebase

**An open-source ERP for a real business: buying, selling, stock and accounting, in one system you run yourself.**

Oakebase is a single-tenant ERP. One deployment serves one business, which can have one or more legal
companies. Each company has a tree of **org units** (who is responsible) and a tree of **locations**
(where things physically are: shops, warehouses, vehicles). The business is **configured, not
modified**: kinds of location, roles, permissions and settings are data, not code.

[License: Apache-2.0](LICENSE) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [Code of conduct](CODE_OF_CONDUCT.md)

---

## What it does

| Area | What you get |
|---|---|
| **Sales** | Sales order → delivery → invoice → customer receipt; quick counter sales; recurring orders |
| **Purchasing** | Purchase order → goods receipt → supplier bill → payment; direct purchases |
| **Inventory** | A stock ledger (not a quantity field), balances, reservations, batches with expiry, transfers between locations, stock counts, moving weighted average cost |
| **Accounting** | Chart of accounts, fiscal periods and closing, double-entry journal, receivables and payables; every stock movement and document posts to the general ledger in the same transaction |
| **Customers and suppliers** | Separate masters: customers are built to grow into a CRM, suppliers stay a lean vendor master (individual farmers alongside registered companies) |
| **Organization** | Companies, org units, locations with capabilities (`SELL`, `RECEIVE`, `HOLD_STOCK`, …) |
| **Access control** | Users, roles and permissions granted at a scope (a company, an org unit or one location); every check asks *permission and scope* on the server |

### Rules the system keeps for you

- **Balances are never stored on master data.** Quantities come from the stock ledger, money from the general ledger.
- **Ledgers are append-only.** The database refuses `UPDATE` and `DELETE` on journal lines, stock movements and the audit log, for every role. Corrections are reversing entries.
- **History is stamped, not looked up.** A document keeps the location and org unit it was recorded under, so a reorganization changes the future, never the past.
- **Every write is safe to retry.** Document writes require an `Idempotency-Key`, updates require `If-Match`.
- **Out-of-scope records answer 404, not 403**, so a user cannot probe which ids exist.

These are enforced by tests, database triggers or configuration, not by convention. The full list is in
[CLAUDE.md](CLAUDE.md) under "Non-negotiable rules".

## Status

**Pre-1.0. Running in production at one food distributor; not yet a general-purpose product.** Be aware:

- Defaults are Bangladesh-first: base currency `BDT`, time zone `Asia/Dhaka`. One currency per installation.
- The user interface is in English only.
- The tax design follows Bangladesh VAT and has **not** been reviewed by a tax professional. Check it against your own law before you rely on it.
- APIs and the database schema can still change between releases. Schema changes always ship as new Flyway migrations; applied migrations are never edited.

## Tech stack

| Part | Technology |
|---|---|
| Backend (`core/`) | Java 25, Spring Boot 4, Spring Security (JWT, RS256), JPA/Hibernate, Flyway |
| Database | PostgreSQL 18, one schema per module |
| Web (`web/`) | Next.js 16, React 19, TypeScript, TanStack Query, Tailwind CSS |
| Tests | JUnit, ArchUnit, Testcontainers with real PostgreSQL (no H2), Vitest, Playwright |

## Quick start (development)

You need **JDK 25**, **Docker** with Compose, **Node.js 24** and **pnpm** (via `corepack enable`).

```bash
git clone https://github.com/iammahbubalam/oakebase.git
cd oakebase
make doctor                               # checks java, maven, docker and compose
(cd web && corepack enable && pnpm install)
make env-init                             # writes env/*.env: database passwords, JWT signing key, first admin
make dev                                  # PostgreSQL + backend (:8080) + web app (:3001), in the background
make credentials                          # prints the web address and the admin login
make demo                                 # optional: loads a demo company through the API
```

`make status` shows what is running, `make stop` stops it, `make help` lists every command.
The `env/*.env` files hold real secrets for your machine. They are git-ignored; never commit them.

## Tests

```bash
make test        # backend unit and architecture tests, fast, no Docker
make verify      # everything: unit, architecture and integration tests (needs Docker)
cd web && pnpm check   # web lint, types, unit tests, formatting, API contract
```

The integration tests run against a real PostgreSQL in a container, because locking, deferred
constraints and triggers cannot be tested any other way.

## Repository layout

```
core/      Spring Boot backend: one package per module, each with api/ (public) and internal/ (private)
web/       Next.js web app
docs/      architecture specification, implementation guide, plans, API catalogs
deploy/    production deployment kit (Docker Compose, release and backup scripts)
scripts/   demo data loader, data importer, local stack helpers
```

Modules talk to each other only through their `api/` packages; a test fails the build if one reaches
into another's `internal/`. Start with
[docs/core/architecture/03-implementation-guide.md](docs/core/architecture/03-implementation-guide.md);
the [architecture specification](docs/core/architecture/02-architecture-specification.md) is the
authority on design detail. The web app has its own guide: [docs/web/HANDBOOK.md](docs/web/HANDBOOK.md).

## Contributing

Contributions are welcome: bug reports, documentation, localisation for other countries, and code.
Read [CONTRIBUTING.md](CONTRIBUTING.md) first. Every contributor signs the
[Contributor License Agreement](CLA.md) once, on their first pull request.

Report security problems privately as described in [SECURITY.md](SECURITY.md), never in a public issue.

## License

Copyright 2026 Md. Mahbub Alam.

Oakebase is licensed under the [Apache License, Version 2.0](LICENSE). You may use, modify and
distribute it, including commercially, under the terms of that licence. See [NOTICE](NOTICE) for
attributions.

The name "Oakebase" is not covered by the licence. See [TRADEMARK.md](TRADEMARK.md) for how you may use it.

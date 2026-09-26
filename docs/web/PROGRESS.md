# Oakebase Web — Progress Checkpoint

**Read this first every session that touches `web/`.** Update it when a slice lands.
The backend has its own checkpoint: `docs/core/PROGRESS.md`. This file tracks the frontend only.

| | |
|---|---|
| Current phase | **Phase W0 — scaffold** (web plan 01, approved 2026-09-26). |
| Next action | Build web plan 01: Next.js 16.3.6 project, BFF sign-in, typed API client, app shell, Products reference screen. |
| Last updated | 2026-09-26 |
| Blocked on | The Products screen's list waits on core plan 18's pagination envelope (`docs/core/plans/18-frontend-readiness.md`); everything else can proceed. |
| Build | Not yet built. |

Backend contract: `/v3/api-docs` (OpenAPI) · errors: `docs/core/api/error-catalog.md` ·
permissions: `docs/core/api/permission-catalog.md`. Conventions: `web/AGENTS.md`.

## Where things live

| | |
|---|---|
| Web plans | `docs/web/plans/NN-<name>.md` — numbered separately from `docs/core/plans/` |
| Web backlog | `docs/web/BACKLOG.md` |
| Web code | `web/` |

## Phase W0 — Scaffold (web plan 01)

- [ ] Next.js 16.3.6 + TypeScript strict + pnpm + Tailwind 4 + shadcn/ui
- [ ] Typed API client generated from the backend's OpenAPI (`pnpm gen:api`), drift-checked in CI
- [ ] Sign-in through the Next.js server (BFF): tokens in httpOnly cookies, refresh-once proxy,
      `Idempotency-Key` on every POST, route guard
- [ ] App shell: sidebar per module, org/branch switcher, error/empty states, toasts with the
      backend's error `code`
- [ ] Products reference screen: cursor list, create, edit with `If-Match`, archive, field errors
- [ ] Placeholder route for every module
- [ ] Vitest unit tests; Playwright smoke against `make demo`
- [ ] CI workflow `.github/workflows/web.yml`; `make web`, `make web-check`
- [ ] `web/README.md`, `web/AGENTS.md`

**Exit criterion:** a frontend developer clones, runs `make demo` + `make web`, signs in, and
builds their next screen by copying Products, without touching auth, the API client or the shell.

## Phase W1 — Module screens (not planned yet)

One plan per module, in the order the business uses them: Sales (orders, quick sale, deliveries,
invoices, receipts) → Inventory (stock, adjustments, transfers) → Purchasing → Customers /
Suppliers / Catalog → Accounting (journal, trial balance, statements) → Users & roles.

---

## Decision log

Append; do not rewrite history.

| Date | Decision | Reason |
|---|---|---|
| 2026-09-26 | **Next.js 16.3.6** (the current latest), App Router, TypeScript strict. | Owner's choice. |
| 2026-09-26 | **Backend-for-frontend auth:** the browser talks only to the Next.js server; tokens live in httpOnly, Secure, SameSite=Lax cookies; Next.js calls Spring with `Authorization: Bearer`. | Owner, over "tokens held in the browser". A refresh token lives 30 days — keeping it out of reach of any injected script matters more than the extra hop. No CORS needed. |
| 2026-09-26 | **shadcn/ui + Tailwind 4** for components. | Owner. Components are copied into the repo, so they are owned code, not a dependency to fight. |
| 2026-09-26 | **pnpm** via corepack. | Owner. Lockfile committed. |
| 2026-09-26 | **Web docs separate from core docs** — `docs/web/` with its own PROGRESS, BACKLOG and numbered plans. | Owner. The two tracks move at different speeds and will likely have different people. |

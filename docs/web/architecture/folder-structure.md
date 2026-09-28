# Folder structure

**Status: ACCEPTED 2026-09-28** (ADR-010, ADR-011, ADR-012).

The goal is that **where a file goes is obvious, and a wrong import fails the lint**, not the
review. Two rules from the backend carry over unchanged (`CLAUDE.md`, guide §1): *one folder, one
kind of thing*; *create a folder when its first file exists, never in advance* (rule B5). The tree
below shows where things **will** go — only folders that have a file are created.

## The tree

```
web/src/
├── proxy.ts                         Next.js request proxy (was "middleware"): route guard and the
│                                    ONE place a session is refreshed (ADR-009). Logic lives in lib/session.
│
├── app/                             ROUTES ONLY. Thin files that read params, call a feature's server
│   │                                loader and compose feature components. No business rules, no data
│   │                                shaping, no fetch.
│   ├── layout.tsx                   <html>, fonts, root providers that every page needs (none today)
│   ├── global-error.tsx             last-resort error UI (its own <html>)
│   ├── not-found.tsx
│   ├── (auth)/login/page.tsx        public pages
│   ├── (app)/[org]/…                signed-in pages, one folder per Oakebase area, e.g.
│   │   ├── layout.tsx                 the app shell (server): session, organization, menu
│   │   ├── page.tsx                   home
│   │   ├── error.tsx  loading.tsx     segment-level states
│   │   ├── catalog/products/page.tsx            list
│   │   ├── catalog/products/new/page.tsx        create
│   │   └── catalog/products/[id]/page.tsx       detail (+ edit in place or /edit)
│   │                                (`[org]` = organization code, ADR-012)
│   └── api/                         BFF Route Handlers only
│       ├── auth/login/route.ts, auth/logout/route.ts
│       └── backend/[...path]/route.ts   the browser's only way to reach Spring
│
├── features/                        ONE FOLDER PER OAKEBASE AREA — everything that area owns.
│   │                                Names match the backend modules, so a backend change maps 1:1:
│   │                                organization, identity, catalog, customer, supplier, inventory,
│   │                                purchasing, sales, accounting, audit.
│   └── catalog/
│       ├── index.ts                 PUBLIC, client-safe: components and types other code may use
│       ├── server.ts                PUBLIC, server-only: loaders a page may call     [server-only]
│       ├── server/                  loaders: call the server API client, map, return the minimum
│       │   └── products.ts                                                           [server-only]
│       ├── components/              feature UI. Server by default; client leaves are *.client.tsx
│       │   ├── product-table.tsx
│       │   └── product-form.client.tsx
│       ├── queries.ts               query-key factory + query options for this feature's client reads
│       ├── mutations.ts             mutation hooks: Idempotency-Key per intent, If-Match, invalidation
│       ├── schemas.ts               form and URL-parameter schemas
│       ├── mappers.ts               backend type → view shape, one named function per shape
│       └── policies.ts              UI capability decisions ("can this user archive this product?")
│                                    — pure functions over can(), unit-tested
│
├── components/
│   ├── ui/                          primitives (shadcn on Base UI): Button, Input, Dialog, Table…
│   │                                Know nothing about Oakebase.
│   ├── layout/                      the app shell: sidebar, top bar, organization switcher, page frame
│   └── patterns/                    proven cross-feature patterns: PageHeader, EmptyState, ErrorState,
│                                    NoPermission, LoadMoreTable, FormField, ConfirmDialog
│
├── domain/                          Oakebase vocabulary, framework-free, pure TypeScript, unit-tested:
│                                    money and quantity formatting, dates in the organization's
│                                    timezone, permission codes (generated), can(permission, scope),
│                                    shared status meta (ACTIVE/ARCHIVED)
│
├── data/                            talking to the backend
│   ├── api/                         generated schema + openapi.json, browser client, server client
│   │                                [server-only], ApiError normalization, cursor types, the
│   │                                browser's calls to our own auth routes (`auth.ts`)
│   ├── query/                       QueryClient factory, key conventions, hydration helper,
│   │                                mutation helper, idempotency-key hook, cache reset
│   └── session/                     the current user: getSession() from /me, cached per request
│                                    [server-only]
│
└── lib/                             infrastructure with no knowledge of Oakebase data:
    ├── config/                      server-side environment settings (`OAKEBASE_API_URL`) [server-only]
    ├── session/                     cookie names/options, token refresh, JWT expiry, Origin check [server-only]
    ├── url/                         search-param parsing, safeNext (open-redirect guard)
    ├── errors/                      error category → user-facing message and recovery action
    ├── cn.ts                        the shadcn class helper
    └── telemetry/                   client error reporting to our own server log (ADR-017)
```

Tests sit next to the file they test (`money.ts` → `money.test.ts`). End-to-end tests live in
`web/e2e/`, outside `src/`.

## One rule per folder

| Folder | Holds | Never holds |
|---|---|---|
| `app/**/page.tsx`, `layout.tsx` | params reading, one loader call per feature (in parallel), composition | business rules, `fetch`, data shaping, `"use client"` |
| `app/api/**` | the BFF Route Handlers (auth, backend proxy) | UI; per-feature endpoints (the proxy covers them) |
| `proxy.ts` | route guard + session refresh (via `lib/session`) | data fetching, authorization decisions |
| `features/<x>/server/` | loaders: call the server API client, map, return minimal props | client code, React state |
| `features/<x>/components/` | the feature's UI | calls to the API client (use queries/mutations/loaders) |
| `features/<x>/queries.ts`, `mutations.ts` | the feature's client reads/writes and their keys | UI |
| `features/<x>/index.ts`, `server.ts` | the only two things other folders may import from a feature | implementation |
| `components/ui/` | generic primitives | anything Oakebase-specific; imports from `features`, `data`, `domain` |
| `components/layout/` | the shell | feature logic |
| `components/patterns/` | a pattern that exists for real in ≥ 2 features (rule B7) | a pattern used once |
| `domain/` | pure functions and types about Oakebase concepts | React, Next.js, `fetch`, `window` |
| `data/api/` | the typed clients and error normalization | UI, session decisions |
| `data/query/` | TanStack Query setup and helpers | feature-specific keys (those live in the feature) |
| `data/session/` | who is signed in, what they may do | cookies (that is `lib/session`) |
| `lib/<x>/` | one piece of infrastructure per folder | Oakebase data, `utils/`/`helpers/`/`common/` junk drawers |

## Dependency direction

```
            app (routes, route handlers, proxy.ts)
              │
              ▼
          features  ──(public index/server only)──►  other features, in the backend's direction
              │                                        (sales → customer, catalog, inventory …)
              ▼
     components/patterns ──► components/layout ──► components/ui
              │
              ▼
        data  ──►  lib  ──►  domain          (each layer may use the ones to its right;
                                              nothing imports leftwards or upwards)
```

- **Deviation from the MASTER_PROMPT sketch (accepted in ADR-010):** the sketch draws
  `domain ← data ← lib` (lib above data). I propose `data → lib → domain` instead: `lib` holds
  low-level infrastructure (cookie names, URL parsing) that `data` needs — the server API client
  must read the access-token cookie, and the cookie's name belongs to `lib/session`. With the
  sketch's direction that import would point upwards. The "current user" (`/me`) is backend data,
  so it moves to `data/session`.
- **Features depend on each other only in the backend's direction** — the same rule as
  `CLAUDE.md`'s module map: `sales` may use `customer`, `catalog`, `inventory`, `organization`;
  `purchasing` may use `supplier`, `catalog`, `inventory`, `organization`; `sales` and
  `purchasing` never use each other.
- **Server-only files** start with `import "server-only"`; importing one into client code fails
  `next build` (Next docs, "Preventing environment poisoning"). Each feature has two public entry
  points because one mixed `index.ts` would drag server code into any client component that
  imports it.

## What enforces what

| Rule | Enforced by | Status |
|---|---|---|
| Server-only code never reaches the browser | `server-only` import → build error | `[build]` (`lib/session/*`, `lib/config/*`) |
| No import upwards / across layers (the arrows above) | ESLint `import/no-restricted-paths` zones | `[lint]` — `eslint.config.mjs`, proven by `pnpm lint:fixtures` |
| A feature is imported only through `index.ts` / `server.ts` | ESLint `no-restricted-imports` patterns (`@/features/*/*`) | `[lint]` — `eslint.config.mjs`, proven by `pnpm lint:fixtures` |
| Features follow the backend's dependency direction | `import/no-restricted-paths` zones per feature | `[lint]` — `eslint.config.mjs`, proven by `pnpm lint:fixtures` |
| No import cycles | ESLint `import/no-cycle` | `[lint]` — `eslint.config.mjs`, proven by `pnpm lint:fixtures` |
| No `fetch(` outside `data/` and `lib/session` | ESLint `no-restricted-syntax` | `[lint]` — `eslint.config.mjs`, proven by `pnpm lint:fixtures` |
| `page.tsx`/`layout.tsx` never `"use client"` | ESLint `no-restricted-syntax` on the directive in those files | `[lint]` — `eslint.config.mjs`, proven by `pnpm lint:fixtures` |
| Client files are `*.client.tsx` and start with a reason comment | review; a small lint rule later if it slips | `[review]` |
| One folder, one kind of thing; folders only when needed | review | `[review]` |

**No new dependency is needed** (ADR-011): `eslint-plugin-import` already ships inside
`eslint-config-next@16.3.6` (its `dependencies` list it), which registers the `import/` rules. If the
owner prefers a dedicated boundaries plugin, that is a new dev dependency and needs a yes.

## The feature lifecycle, walked through for Products

| Question | Answer |
|---|---|
| **Route** | `app/(app)/[org]/catalog/products/page.tsx` (list), `…/new/page.tsx`, `…/[id]/page.tsx`. Each is a Server Component: reads `params`/`searchParams`, calls `features/catalog/server` loaders in parallel, renders feature components. |
| **Components** | `features/catalog/components/`: `product-table.tsx` (server rows), `products-load-more.client.tsx`, `product-form.client.tsx`, `archive-product-button.client.tsx`. |
| **Initial data** | `features/catalog/server/products.ts` → `loadProductsPage(org, cursor)` calls the **server API client** (`data/api/server`) → Spring `GET /api/v1/products?organizationId=&limit=`. Result mapped to the columns the table shows. |
| **Interactive reads** | `features/catalog/queries.ts`: `productKeys.list(orgId)` and `productListOptions(orgId)`; "load more" goes through the browser client → `/api/backend` proxy. The server prefetches page 1 into the same key (ADR-008 option a). |
| **Mutations** | `features/catalog/mutations.ts`: `useCreateProduct(orgId)`, `useUpdateProduct(id)` (sends `If-Match: "<version>"`), `useArchiveProduct(id)`. Each invalidates `productKeys.all(orgId)` and calls `router.refresh()` for server-rendered parts. |
| **Validation** | `features/catalog/schemas.ts`: the form schema (UX only, mirrors `CreateProductRequest`'s Bean Validation); the backend is the authority. Backend `details[].field` errors are mapped onto form fields. |
| **Domain rules** | None re-implemented. Display rules only: status badge (`domain`), quantity formatting (`domain/quantity`). |
| **Types** | From `data/api/schema.d.ts` (`components["schemas"]["ProductView"]`); view shapes derived in `mappers.ts` — never re-declared field by field. |
| **Cache policy** | List: fresh 30 s, invalidated by any product mutation in the same organization; cleared on organization switch and sign-out. Detail: fresh until a mutation on it. |
| **Permissions** | `features/catalog/policies.ts`: `canManageProducts(session, org)` = `can(CATALOG.PRODUCT_MANAGE, org)`. Hides buttons only; the backend decides. |
| **Tests** | `mappers.test.ts`, `policies.test.ts`, `schemas.test.ts` (unit); the form's field-error mapping (component test); list → create → edit → 412 → archive (E2E against the real backend, W-034). |
| **API fails** | Loader throws an `ApiError` → the segment's `error.tsx` shows category-specific recovery with the `correlationId`; a failed "load more" keeps loaded rows and shows retry in the table footer. |
| **Data is stale** | Edit with an old `If-Match` → 412 → "This product was changed by someone else — reload to see the latest" (form keeps the user's input until they choose). |
| **Session expires** | Page load: `proxy.ts` refreshes before render. Mid-session call: the proxy route refreshes once and retries; if refresh fails → 401 → full reload to `/login?next=<current path>`. |

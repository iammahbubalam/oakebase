# Folder structure

**Status: ACCEPTED 2026-09-28** (ADR-010, ADR-011, ADR-012). Area/object shape, manifests and the
generator added in W-003b, owner approved 2026-09-28.

The goal is that **where a file goes is obvious, adding a screen is mechanical, and a wrong import
fails the lint** — not the review. Two rules from the backend carry over unchanged (`CLAUDE.md`,
guide §1): _one folder, one kind of thing_; _create a folder when its first file exists, never in
advance_ (rule B5). The tree shows where things **will** go; only folders with a file exist.

## Area → object

- **Area** = a backend module: `organization`, `identity`, `catalog`, `customer`, `supplier`,
  `inventory`, `accounting`, `purchasing`, `sales`, `audit`. Areas decide who may depend on whom
  (`web/features.config.mjs`, mirroring `CLAUDE.md`'s module map).
- **Object** = one thing a user works with inside an area: `sales/orders`, `sales/deliveries`,
  `catalog/products`, `catalog/categories`. **Every object has the same file names**, so
  `orders/mutations.ts` is always where order saving lives.

## The tree

```
web/
├── features.config.mjs              the area map + route root — read by ESLint AND the generator
├── eslint/oakebase-plugin.mjs       our own lint rules (local file, no dependency)
├── scripts/new-object.mjs           pnpm new:object <area>/<object> --view <XxxView>
├── scripts/templates/object/        what the generator writes (grows as infrastructure lands)
└── src/
    ├── proxy.ts                     request guard + the ONE place a session is refreshed (ADR-009)
    │
    ├── app/                         ROUTES ONLY. Thin: read params, call the area's loader, render
    │   │                            the area's component. No business rules, no data shaping, no fetch.
    │   ├── layout.tsx               <html>, root providers
    │   ├── (auth)/login/page.tsx
    │   ├── (app)/page.tsx           `/` → redirect to the user's organization
    │   ├── (app)/[org]/             signed-in pages (`[org]` = organization code in lower case, ADR-012)
    │   │   ├── layout.tsx           the shell: collects every area's menu from features/registry.ts
    │   │   ├── page.tsx             home
    │   │   ├── [...section]/        placeholder for menu entries without a screen yet
    │   │   └── <route>/             one folder per object, created by the generator:
    │   │         page.tsx · loading.tsx · error.tsx · new/page.tsx · [id]/page.tsx
    │   └── api/                     BFF route handlers only: auth/login, auth/logout, backend/[...path]
    │
    ├── features/
    │   ├── registry.ts              every area's manifest, in business order (one line per area)
    │   └── <area>/                  e.g. sales
    │       ├── manifest.ts          menu entries + required permission — plain data
    │       ├── index.ts             PUBLIC, browser-safe exports
    │       ├── server.ts            PUBLIC, server-only exports                    [server-only]
    │       └── <object>/            e.g. orders
    │           ├── loaders.ts       page data from Spring via the server client     [server-only]
    │           ├── mappers.ts       backend view → what the screen shows (one function per shape)
    │           ├── keys.ts          cache keys, organization first
    │           ├── queries.ts       browser reads: load more, search
    │           ├── mutations.ts     create / edit / commands (Idempotency-Key, If-Match built in)
    │           ├── schemas.ts       form and URL-filter schemas
    │           ├── policies.ts      "may this user do X here" — pure, over can()
    │           ├── components/      *.tsx server · *.client.tsx browser
    │           └── *.test.ts        next to what they test
    │
    ├── components/
    │   ├── ui/                      primitives (shadcn on Base UI). Know nothing of Oakebase.
    │   ├── shell/                   sidebar, top bar, organization switcher, menu types
    │   └── patterns/                proven cross-area patterns: PageHeader, EmptyState, ErrorState,
    │                                LoadMoreFooter, FormField, FormActions, FormError, StaleBanner,
    │                                CodeInput, CheckboxField, FormDialog, ConfirmDialog, LifecycleButton,
    │                                StatusBadge, MoneyText, DateTimeText, SearchBox,
    │                                DetailSection/DetailField  (catalog: component-design.md §5)
    ├── data/
    │   ├── api/                     browser client · server client [server-only] · errors · auth calls
    │   ├── query/                   QueryClient factory, key helpers, hydration, mutation helper
    │   ├── forms/                   useSubmitForm (one submit lifecycle) + zod field builders
    │   └── session/                 current user: server getSession() [server-only] + browser snapshot
    ├── lib/                         infrastructure that knows no Oakebase data:
    │   ├── config/                  the ONLY place environment variables are read     [server-only]
    │   ├── session/                 cookie names/options, refresh, Origin check        [server-only]
    │   ├── url/                     search params, safeNext
    │   ├── errors/                  error category → message and recovery action
    │   └── cn.ts
    ├── domain/                      pure Oakebase vocabulary: money, quantity, dates, can()
    └── generated/                   API types, OpenAPI spec, permission codes. Scripts write it;
                                     nobody edits it (`gen:api:check`, `gen:permissions:check`).
```

Tests sit next to the file they test. End-to-end tests live in `web/e2e/`, outside `src/`.

## Adding a screen

1. `pnpm new:object catalog/categories --view CategoryView`
   (`--route /customers` when the mirrored URL reads badly; `--dry-run` to preview). It refuses an
   unknown area, a view the spec does not have, a view without `id`, and any existing file.
2. `mappers.ts`: the columns the screen shows, a test line for each.
3. The area's `manifest.ts`: add the menu entry (or set `ready: true` on the existing one).
4. `pnpm check` — rules, tests, API drift, and that the templates still pass.
5. Open the page in the browser.

The generator writes what compiles today: `keys.ts` (on `orgKey`), `mappers.ts` + test, the page
component, and the route's `page` / `loading` / `error`. The shared helpers the other files use
all exist (`serverApi`, `can()`, `prefetched`, `useApiMutation`, `useCursorList`,
`parseSearchParams`); the Products reference feature (W-027 … W-031) uses them first, and its files
become the `loaders` / `queries` / `schemas` / `mutations` / `policies` templates — see
`web/scripts/templates/object/README.md`. `pnpm new:object:check` generates a
probe object, lints, type-checks, tests and format-checks it, and removes it, so a broken template
fails `pnpm check`.

## Adding an area

1. Add it to `features.config.mjs` with the areas it may use — the backend's module map decides.
2. Create `features/<area>/manifest.ts` and add one line to `features/registry.ts`
   (`registry.test.ts` fails if a manifest on disk is missing from the registry).
3. `pnpm new:object <area>/<object>` for its first screen.

## One rule per folder

| Folder                                                | Holds                                                         | Never holds                                           |
| ----------------------------------------------------- | ------------------------------------------------------------- | ----------------------------------------------------- |
| `app/**/page.tsx`, `layout.tsx`                       | params, one loader call per area (in parallel), composition   | business rules, `fetch`, data shaping, `"use client"` |
| `app/**/error.tsx`                                    | the segment's error boundary (`"use client"`, Next's rule)    | recovery logic beyond `ErrorState`                    |
| `app/api/**`                                          | the BFF route handlers                                        | UI; per-area endpoints (the proxy covers them)        |
| `proxy.ts`                                            | route guard + session refresh (via `lib/session`)             | data fetching, authorization decisions                |
| `features/registry.ts`                                | the list of area manifests                                    | anything else                                         |
| `features/<area>/manifest.ts`                         | menu entries: href, label, icon name, permission, description | components, functions                                 |
| `features/<area>/index.ts`, `server.ts`               | the only two things other folders may import from an area     | implementation                                        |
| `features/<area>/<object>/loaders.ts`                 | server client call, map, return the minimum                   | client code, React state                              |
| `features/<area>/<object>/components/`                | the object's UI                                               | API calls (use loaders/queries/mutations)             |
| `features/<area>/<object>/queries.ts`, `mutations.ts` | the object's browser reads/writes                             | UI                                                    |
| `components/ui/`                                      | generic primitives                                            | anything Oakebase-specific                            |
| `components/shell/`                                   | the app frame and menu types                                  | area logic, area imports (the menu arrives as props)  |
| `components/patterns/`                                | a pattern used for real in ≥ 2 areas (rule B7)                | a pattern used once                                   |
| `data/api/`                                           | typed clients, error normalization                            | UI, session decisions                                 |
| `data/query/`                                         | TanStack Query setup and helpers                              | object keys (those live in the object)                |
| `data/session/`                                       | who is signed in, what they may do                            | cookie handling (`lib/session`)                       |
| `lib/<x>/`                                            | one piece of infrastructure per folder                        | Oakebase data; `utils/`/`helpers/` junk drawers       |
| `domain/`                                             | pure functions and types about Oakebase concepts              | React, Next.js, `fetch`, `window`                     |
| `generated/`                                          | script output                                                 | hand edits                                            |

## Dependency direction

```
            app (routes, route handlers, proxy.ts)
              │
              ▼
          features  ──(index.ts / server.ts only)──►  other areas, in the backend's direction
              │                                        (sales → customer, catalog, inventory …)
              ▼
     components/patterns ──► components/shell ──► components/ui
              │
              ▼
        data  ──►  lib  ──►  domain  ──►  generated     (each layer may use the ones to its right)
```

- **`data → lib → domain`** (ADR-010) rather than the MASTER_PROMPT sketch's `domain ← data ← lib`:
  `lib/session` owns the cookie names the server API client in `data` needs.
- **The shell never imports areas.** The layout passes `MENU` from `features/registry.ts` into the
  sidebar and the home page as props; the shell only knows the `MenuEntry` type and the icon map.
- **Areas depend on each other only in the backend's direction**: `sales` may use `customer`,
  `catalog`, `inventory`, `accounting`, `organization`; `purchasing` the same with `supplier`;
  `sales` and `purchasing` never meet.
- **Two public entry points per area** because one mixed `index.ts` would drag server code into
  every client component that imports it.

## What enforces what

All `[lint]` rules are in `web/eslint.config.mjs` (import direction through the `import/` plugin
eslint-config-next already ships; the rest in `web/eslint/oakebase-plugin.mjs`), and every one has
a case in `pnpm lint:fixtures` that proves it fires — the script also fails if a plugin rule has no
case. Rule codes refer to `rules.md`.

| #   | Rule                                                                                                                                     | Enforced by                                                                    |
| --- | ---------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------ |
| 1   | Layers import only downwards (arrows above) — B1                                                                                         | `import/no-restricted-paths`                                                   |
| 2   | Areas follow the backend's module direction — B2                                                                                         | `import/no-restricted-paths`, zones from `features.config.mjs`                 |
| 3   | Outside an area, only `index.ts` / `server.ts`; only the registry reads `manifest.ts` — B2                                               | `no-restricted-imports`                                                        |
| 4   | No import cycles — B3                                                                                                                    | `import/no-cycle`                                                              |
| 5   | `import "server-only"` in `loaders.ts`, `server.ts`, `lib/config`, `lib/session`, `data/session` (non-client), `data/api/server.ts` — C5 | `oakebase/require-server-only`, then `next build`                              |
| 6   | `"use client"` ⇔ `*.client.tsx`; `error.tsx` always has it — C10                                                                         | `oakebase/client-boundary`                                                     |
| 7   | Pages and layouts are never Client Components — C3                                                                                       | `oakebase/client-boundary`                                                     |
| 8   | No `fetch()` outside `data/`, `lib/session`, `app/api` — D1                                                                              | `oakebase/no-fetch`                                                            |
| 9   | `process.env` only in `lib/config` (`NODE_ENV` excepted) — F13                                                                           | `oakebase/no-process-env`                                                      |
| 10  | `next/headers` and `document.cookie` only in session code — F14                                                                          | `oakebase/no-cookie-access`                                                    |
| 11  | No `"use server"` (one way to write) — E7                                                                                                | `oakebase/no-server-actions`                                                   |
| 12  | No `dangerouslySetInnerHTML` — F6                                                                                                        | `react/no-danger`                                                              |
| 13  | `generated/` is script output only — A2                                                                                                  | `pnpm gen:api:check`, `pnpm gen:permissions:check`, `pnpm api:inventory:check` |
| +   | An area's `index.ts` stays browser-safe — B8                                                                                             | `oakebase/browser-safe-entry`                                                  |
| +   | Every manifest is registered, named after its folder, hrefs unique — B9                                                                  | `src/features/registry.test.ts`                                                |
| +   | Generated objects pass every rule — B10                                                                                                  | `pnpm new:object:check`                                                        |

Still `[review]`: one folder, one kind of thing (B6); folders only when needed (B5); thin routes (B4).

## The object lifecycle, walked through for Products

| Question              | Answer                                                                                                                                                                                              |
| --------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Create**            | `pnpm new:object catalog/products --view ProductView`.                                                                                                                                              |
| **Route**             | `app/(app)/[org]/catalog/products/page.tsx` (list), `new/page.tsx`, `[id]/page.tsx`. Server Components: read `params`/`searchParams`, call `@/features/catalog/server` loaders in parallel, render. |
| **Components**        | `features/catalog/products/components/`: `product-table.tsx`, `products-load-more.client.tsx`, `product-form.client.tsx`, `archive-product-button.client.tsx`.                                      |
| **Initial data**      | `products/loaders.ts` → `loadProductsPage(org, cursor)` → server API client (`data/api/server`) → Spring `GET /api/v1/products?organizationId=&limit=`; mapped to the columns the table shows.      |
| **Interactive reads** | `products/queries.ts` on `productsKeys.list(orgId, filters)` from `products/keys.ts`; "load more" goes through the browser client → `/api/backend`. The server prefetches page 1 into the same key. |
| **Mutations**         | `products/mutations.ts`: create (optional Idempotency-Key), update (`If-Match: "<version>"`), archive. Each invalidates `productsKeys.all(orgId)` and refreshes server-rendered parts.              |
| **Validation**        | `products/schemas.ts`: UX-only form schema mirroring `CreateProductRequest`; backend `details[].field` errors mapped onto fields.                                                                   |
| **Types**             | `generated/schema.d.ts` (`components["schemas"]["ProductView"]`); screen shapes derived in `mappers.ts`, never re-declared field by field.                                                          |
| **Permissions**       | `products/policies.ts`: `canManageProducts(session, org)` = `can(CATALOG.PRODUCT_MANAGE, org)`. Hides buttons only; the backend decides.                                                            |
| **Menu**              | `features/catalog/manifest.ts`: the `/catalog/products` entry with `permission: "CATALOG.PRODUCT_READ"`, `ready: true`.                                                                             |
| **Tests**             | `mappers.test.ts`, `policies.test.ts`, `schemas.test.ts` next to their files; list → create → edit → 412 → archive end to end (W-034).                                                              |
| **API fails**         | Loader throws `ApiError` → the segment's `error.tsx` shows `ErrorState` with the code and `correlationId`; a failed "load more" keeps loaded rows.                                                  |
| **Stale edit**        | Old `If-Match` → 412 → "changed by someone else — reload to see the latest", the form keeps the user's input.                                                                                       |
| **Session expires**   | Page load: `proxy.ts` refreshes before render. Mid-session: the proxy route refreshes once and retries; if that fails → 401 → reload to `/login?next=…`.                                            |

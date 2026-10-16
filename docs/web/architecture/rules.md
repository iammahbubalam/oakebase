# Oakebase web — engineering rules

**Status: DRAFT v1 (2026-09-27) — checked against the code in Phase 1, waiting for the owner's
approval.** v0 was written from the owner's requirements before the audit; the changes made in
Phase 1 are listed at the end, each with its reason. Nothing here is final until the owner approves
it.

Every rule carries a tag saying what enforces it **today**, the same convention as the backend's
`CLAUDE.md`. Keep the tags honest — a false `[lint]` buys false confidence.

`[lint]` ESLint fails · `[type]` TypeScript fails · `[test]` a test fails · `[build]` the build
fails · `[ci]` CI fails · `[review]` only care does · `[todo]` enforcement is planned, not built.

The one rule above all others: **make the correct path the easiest path.** When a rule below can
only be enforced by `[review]`, look for a way to make a machine enforce it instead.

How quality is judged: **not** by how complete the screens look or how much code exists, but by
correctness, boundaries, changeability, performance, security, data integrity, failure handling,
and how hard it is for a future engineer to introduce a bug by accident.

---

## A. Backend contract

- **A1** `[review]` The backend (`core/`) is the source of truth. Never invent an endpoint, field,
  status, permission, workflow, calculation or default. If it is not in the OpenAPI spec or the
  backend code, it does not exist.
- **A2** `[todo: ci]` API types are generated from the backend's OpenAPI spec (`pnpm gen:api`), never
  hand-written. `pnpm gen:api:check` exists and fails when the types drift from the committed spec;
  it runs in CI once `web.yml` exists (W-082). No parallel hand-made `ProductDTO`,
  `UIProduct`, `TableProduct` copies of a backend type.
- **A3** `[review]` A frontend-only shape (a table row, a form value) is derived from the generated
  type in one named mapper, next to the feature that needs it — never re-declared field by field.
- **A4** `[review]` Data from outside the app (API responses, URL params, `localStorage`) is
  untrusted. Parse it at the boundary with a schema where the cost of it being wrong is real
  (URL params always; API responses where the contract is known to vary).
- **A5** `[review]` State changes are backend **commands** (`POST /…/{id}/confirm`), shown as
  buttons. Never edit a `status` field.
- **A6** `[review]` Posted documents and ledger rows are append-only. No edit or delete in the UI —
  only the backend's own reverse command, where one exists.
- **A7** `[review]` Master data is archived and activated, never deleted.
- **A8** `[review]` Deferred backend features (VAT, manufacturing, multi-currency, returns,
  reporting, and the rest in `docs/core/BACKLOG.md`) get no UI.
- **A9** `[review]` If the backend cannot give a screen what it needs, do not fake it — record it in
  `docs/web/open-questions.md` as a backend gap and ask the owner.

## B. Architecture and dependency direction

- **B1** `[lint]` Dependencies point one way:
  `app (routes) → features → components/patterns → components/shell → components/ui`, and
  `data → lib → domain → generated` underneath (everything above may use them). Never the reverse.
  Enforced with ESLint `import/no-restricted-paths` (W-003). Exact direction in `folder-structure.md`.
- **B2** `[lint]` A feature never imports another feature's internals — only its public
  `index.ts` (client-safe) or `server.ts` (server-only), and only in the backend's module direction
  (`sales` → `customer`, `catalog`, `inventory`; never `sales` ↔ `purchasing`). The area map lives in
  `web/features.config.mjs`. Only `features/registry.ts` reads an area's `manifest.ts`.
- **B3** `[lint]` No import cycles (`import/no-cycle`).
- **B4** `[review]` Route files (`page.tsx`, `layout.tsx`) are thin: read params, call the
  feature's server loader, compose feature components. No business logic, no data shaping.
- **B5** `[review]` A package or folder is created when its first file exists, never in advance.
- **B6** `[review]` One folder, one kind of thing. If you cannot name a folder's contents without
  "and", split it. No `utils/`, `helpers/`, `common/`, `misc/` junk drawers — name folders by what
  they hold (`format/`, `url/`, `dates/`).
- **B7** `[review]` No abstraction until the same pattern exists for real at least twice; extract
  on the third copy of difficult logic. No universal table, form, workflow or component factories.
- **B8** `[lint]` An area's `index.ts` is browser-safe: it never re-exports loaders, `server.ts` or
  anything importing `server-only` (`oakebase/browser-safe-entry`).
- **B9** `[test]` Every area folder with a `manifest.ts` is in `features/registry.ts`, each manifest
  is named after its folder, and menu hrefs are unique (`registry.test.ts`).
- **B10** `[test]` A new object starts from `pnpm new:object <area>/<object>`; `pnpm new:object:check`
  proves the templates pass lint, types, tests and format, so a generated object starts compliant.

## C. Server and client boundary

- **C1** `[review]` Components are **Server Components by default**. `"use client"` is an
  architectural decision, not a React keyword.
- **C2** `[review]` Add `"use client"` only when the component itself needs: state, effects, event
  handlers, browser APIs, or a client-only library. Put it on the **smallest leaf** that needs it.
- **C3** `[lint]` `page.tsx` and `layout.tsx` never carry `"use client"`. A page is never a
  Client Component because one button needs `useState`.
- **C4** `[review]` To put server content inside a client wrapper (a dialog, a tab set), pass it
  as `children`/props from the server — do not convert the content to client.
- **C5** `[lint]` `[build]` Server-only modules (session, cookies, server API client, anything reading
  secrets) import `server-only`, so importing them into client code fails the build. The lint
  (`oakebase/require-server-only`) makes sure the import is there in `loaders.ts`, `server.ts`,
  `lib/config`, `lib/session`, `data/session` and `data/api/server.ts`.
- **C6** `[review]` Every `"use client"` file starts with a one-line comment saying why it must be
  client. No reason, no directive. (Exception: the shadcn primitives in `components/ui`, which the
  shadcn CLI writes and rewrites.)
- **C7** `[review]` Props crossing from server to client are the minimum the client needs —
  never a whole backend object "just in case" (it is serialized into the page and visible).
- **C8** `[review]` Do not turn Next.js into a client-side SPA: initial page data, the session,
  permissions and page structure come from the server; the client handles interaction, transient
  state and mutations.
- **C9** `[review]` Server code calls Spring **directly** through the server API client
  (`data/api/server`), never through our own `/api/backend` route — that would be a second HTTP hop
  and fails at build time (Next docs, `backend-for-frontend.md` → Caveats).

- **C10** `[lint]` `"use client"` appears only in files named `*.client.tsx`/`*.client.ts`, and
  every such file starts with it; `error.tsx` always carries it (Next's rule). Hooks need no
  directive. Exception: shadcn primitives in `components/ui` (`oakebase/client-boundary`).

## D. Data, server state and client state

- **D1** `[lint]` No `fetch()` to the backend from components. Server code calls the server
  API client; client code calls feature query/mutation hooks, which call the typed client.
- **D2** `[review]` Server data lives in exactly one place: the server render, or TanStack Query on
  the client. Never copy it into `useState`, context or a global store.
- **D3** `[review]` Client state (open dialog, selected tab, expanded row, draft input) stays local
  to the component that owns it. Lift it only as far as it is truly shared.
- **D4** `[review]` Filters, search, sort and the selected tab — anything a user would
  want to refresh, bookmark or share live in the **URL**, parsed with a schema.
- **D5** `[type]` `[review]` Query keys are built by one factory per feature and start
  `["org", organizationId, …]` for organization-scoped data (`["global", …]` otherwise).
  Cache identity = organization + resource + params. A wrong key is a data-isolation bug. The
  query helpers take only `orgKey(…)`/`globalKey(…)` keys (`AppQueryKey`); what goes after the
  prefix is review.
- **D6** `[review]` The whole query cache is dropped on sign-out (full page reload) and cleared on
  organization switch (`queryClient.clear()` + navigation).
- **D7** `[review]` Independent requests run in parallel. A request waits for another only when it
  needs its result. No waterfalls.
- **D8** `[review]` Every query states its staleness policy (how long it is fresh, what invalidates
  it). Every mutation states what it invalidates.
- **D9** `[review]` Lists use the backend cursor (`{items, nextCursor}`); the cursor is opaque —
  never built or parsed. "Load more"/infinite scroll, no page numbers (there is no total count).
- **D10** `[review]` Stale responses never overwrite fresh ones: rely on query-key identity and
  cancellation (TanStack Query handles this when keys are correct) — never hand-rolled
  `setState` after `await`.
- **D11** `[review]` No large data sets pulled into the browser to filter/sort/aggregate there, and
  no per-row lookups (N+1 over HTTP). If the backend cannot do it, it is a backend gap (A9).
- **D12** `[review]` No server-side caching of Oakebase data: no `'use cache'`, `unstable_cache` or
  `revalidate` on authenticated reads; `React.cache` only to de-duplicate within one request.

## E. Mutations and concurrency

- **E1** `[type]` `[test]` Every write the backend makes idempotent (all document writes — orders,
  receipts, invoices, payments, journal, stock; 25 endpoints, `api-inventory.md`) carries an
  `Idempotency-Key` created **once per user intent** (when the form or action starts) and reused on
  every retry of that intent. The proxy never invents one (a per-request key turns a retry into a
  second document). Master-data creates **accept** an optional key (core plan 19e) — send one per
  intent there too, so a retried create replays instead of answering `…CODE_TAKEN`. The generated
  types require the header on those 25 endpoints; `useIntentKey`/`useApiMutation` keep one key per
  intent (tested: same key on retry, new key on a new intent).
- **E2** `[type]` Master-data `PUT`s send `If-Match: "<version>"` (the ETag is the quoted
  `version` field of the view). **412 `COMMON.VERSION_CONFLICT`** shows "this record was changed by
  someone else — reload" and never silently overwrites; a missing header is a 428 = our bug. The
  generated types require `If-Match` on those 17 endpoints (`ifMatch(version)` formats it).
- **E3** `[review]` Submit buttons are disabled while a submission is in flight; double-click,
  Enter-twice and two-tab resubmits must be safe (E1 makes the backend safe; this makes the UI
  honest).
- **E4** `[review]` No optimistic updates on business documents or money/stock (confirm, deliver,
  invoice, receipt, payment, adjustment, transfer, post, reverse). Success is shown only after the
  backend confirms. Optimistic UI only for harmless UI-only state, with owner approval.
- **E5** `[review]` Mutations are never retried automatically. Queries may retry, but never on 4xx.
- **E6** `[review]` After a successful mutation, invalidate or refresh exactly what it made stale
  (D8) — the record, its list, and any document it touched.
- **E7** `[lint]` No Server Actions (`"use server"`, file-level or inline): writes go one way,
  through the proxy with the mutation helpers (ADR-008, `oakebase/no-server-actions`).

## F. Authentication, permissions, security

- **F1** `[review]` Tokens live only in httpOnly cookies set by the Next.js server. Never in
  `localStorage`, `sessionStorage`, JS memory or a URL.
- **F2** `[review]` Session state is an explicit state machine (signed out → active → refreshing →
  active | signed out), handled in one place (`lib/session` + `proxy.ts`) — not `if (token)` checks
  scattered around.
- **F2a** `[review]` Tokens are refreshed in **exactly one place** (ADR-009). The backend revokes the
  whole session when a refresh token is presented twice.
- **F3** `[review]` The frontend never decides authorization. It may **hide** what the user cannot
  do, using one `can(permission, scope)` function fed by `/me`'s **scoped grants** (organization
  covers its branches and warehouses; branch and warehouse cover only themselves; super admin
  covers all) — never the flat `permissions` list for a button, never `role === "admin"`.
  The backend enforces.
- **F4** `[review]` Permission codes come from `docs/core/api/permission-catalog.md` (ideally from
  a generated constant). Never invent one.
- **F5** `[review]` 404 means "not found or not yours". The UI never hints that an out-of-scope
  record exists.
- **F6** `[lint]` No `dangerouslySetInnerHTML` (`react/no-danger`). No rendering of backend strings as HTML.
- **F7** `[test]` Redirect targets are validated (`safeNext`) — no open redirects.
- **F8** `[review]` Nothing secret in `NEXT_PUBLIC_*` or any client bundle. Assume every byte sent to
  the browser is public.
- **F9** `[review]` Authenticated, per-user data is never put in a cache shared between users
  (Next.js data/full-route cache, CDN). Read the Next.js caching and data-security guides before
  caching anything on the server.
- **F10** `[review]` Cross-origin writes are refused by the proxy; keep it that way.
- **F11** `[review]` Logs never contain tokens, passwords, or personal data.
- **F12** `[review]` Browser storage holds only non-sensitive UI preferences (e.g. last selected
  organization id) — never business data.
- **F13** `[lint]` Environment variables are read only in `lib/config` and imported as typed values
  (`process.env.NODE_ENV` excepted — Next inlines it; `oakebase/no-process-env`).
- **F14** `[lint]` `next/headers` (cookies, request headers) only in `lib/session` and
  `data/session`; the browser never touches `document.cookie` (`oakebase/no-cookie-access`).

## G. Errors, loading and recovery

- **G1** `[review]` One error model. Backend errors become a typed error with `status`, `code`,
  `message`, `correlationId`, field `details`. Branch on `code`/category, never on message text.
- **G2** `[review]` Error categories drive UX: network → retry; 401 → session handling;
  403 → "no permission"; 404 → not found; 400 with field details → field errors; 409 → business
  conflict message (`COMMON.IDEMPOTENCY_KEY_CONFLICT` → wait, retry with the same key);
  412 → reload prompt; 422 → the backend's message; 428 → our bug, reported; 429 → wait and retry
  (honour `Retry-After`); 503 `COMMON.CONCURRENT_CONTENTION` → "busy, try again";
  5xx/unknown → recovery UI with `correlationId`. Full table: `errors-and-recovery.md`.
- **G3** `[review]` Every async view defines: loading, empty, error (with retry), success,
  refreshing, and no-permission. No undefined state.
- **G4** `[review]` Background work never destroys usable UI: existing data stays visible with a
  small refreshing indicator.
- **G5** `[review]` Failure keeps the user's work: form input, filters and position survive an
  error. Recovery beats messages.
- **G6** `[review]` Route segments that can fail have an `error.tsx`; slow sections stream with
  `loading.tsx`/`Suspense` instead of blocking the whole page.

## H. Components and design system

- **H1** `[review]` One canonical primitive per job (Button, Input, Select, Dialog, Table, Tabs,
  Toast, Badge, Skeleton…) in `components/ui`. No `Button2`, `BlueButton`, `NewButton`.
- **H2** `[review]` Primitives own accessibility: focus, keyboard, labels, roles, error wiring.
  Features inherit it instead of re-implementing it.
- **H3** `[review]` Prefer composition (`<Table><Table.Header/>…`) and slots (`toolbar`,
  `rowActions`) over components with many boolean mode props. A component with more than ~8 props
  or any "mode" flag is a design smell to discuss.
- **H4** `[review]` One responsibility per component. Split a component when it mixes data
  loading, layout and interaction for unrelated things; do not split into microscopic pieces with
  no value.
- **H5** `[review]` Forms: typed values, schema validation for UX, backend errors mapped onto
  fields, disabled while submitting (E3), payloads exactly what the backend expects. Client
  validation is UX, never security.
- **H6** `[review]` Tables: server-side paging/filtering/sorting only as far as the backend
  supports; loading/empty/error rows; keyboard use; virtualization only when measured necessary.
- **H7** `[review]` Money and quantities are displayed from backend values with one formatter per
  kind. No money arithmetic with JS `number`.
- **H8** `[review]` Dates: business time (`occurredAt`) shown in the organization's timezone with
  one formatter; `createdAt` only where "when entered" matters.

## I. Performance

- **I1** `[review]` Performance comes from architecture first: fewer requests, less client
  JavaScript, server rendering, correct caching, streaming — before `useMemo`/`memo`.
- **I2** `[review]` Measure before micro-optimising. Memoization needs a measured reason.
- **I3** `[review]` Heavy, rarely used client code is loaded lazily.
- **I4** `[review]` Context holds stable, rarely changing values (session, organization, theme).
  No "god provider"; no fast-changing data sets in context.
- **I5** `[review]` Let Next.js do its job: route-level code splitting and prefetching must not be
  defeated by making whole trees client-side.

## J. TypeScript and code standards

- **J1** `[type]` `strict: true`. No `any` — use `unknown` and narrow. No non-null `!` without a
  comment proving it.
- **J2** `[review]` Model states with discriminated unions and exhaustive `switch` (a `never` check),
  especially for backend status enums.
- **J3** `[lint]` Lint clean; no disabled lint rule without a written reason on the line
  (`-- reason`, enforced by `oakebase/disable-needs-reason`).
  `[todo: ci]` Format clean — `pnpm check` runs `format:check` (W-001); CI arrives with W-082.
- **J4** `[review]` Names say what a thing is in Oakebase's language (`SalesOrderStatusBadge`, not
  `StatusThing`).

## K. Dependencies

- **K1** `[review]` Before adding a package, answer in the task file: do we need it, can existing
  code do it, bundle cost, maintainer and security history, overlap with what we have. Ask the
  owner before adding any runtime dependency.
- **K2** `[todo: ci]` `pnpm audit` (or equivalent) runs in CI; known-vulnerable versions block (W-083).
- **K3** `[review]` Stay on stable features; an experimental Next.js/React feature needs a written
  reason and owner approval.

## L. Testing and quality gates

- **L1** `[review]` Test by risk, not coverage: session and refresh, permission hiding,
  organization isolation of cache, idempotency/ETag handling, mutations, error mapping, critical
  business flows (purchase → receive → bill → pay; order → deliver → invoice → receive).
- **L2** `[review]` Logic that decides something (mappers, `can()`, error mapping, URL parsing) is a
  plain function with a unit test, testable without React.
- **L3** `[review]` End-to-end tests run against the real backend on a throwaway database, never
  against mocks of the backend.
- **L4** `[review]` Test doubles live only in test code; no mock implementations in `src/`.
- **L5** `[todo: ci]` CI runs: typecheck, lint, format check, unit tests, OpenAPI drift, build,
  dependency audit, and the critical E2E flows.
- **L6** `[review]` A task is DONE only when its checks pass **and the owner has verified it by
  hand**.

## M. Observability

- **M1** `[review]` Every unexpected error shown to a user carries the backend `correlationId`.
- **M2** `[review]` Client errors are reported with route, request, error category and app version
  — never tokens or personal data. (Where they are reported to is an open question for the owner.)

## N. Working process

- **N1** Plan first; stop for approval; one reviewable task at a time.
- **N2** Never commit unless the owner says so; no AI attribution in commits; frontend commits
  separate from backend commits.
- **N3** This chat edits `web/` and `docs/web/` only.
- **N4** Stop any server you started once you are done checking.
- **N5** A settled decision is not reopened without new evidence; record decisions in
  `docs/web/decisions.md`.

---

## Changes in v1 (Phase 1 audit, 2026-09-27)

| Rule    | Change                                                                 | Reason                                                                                                                  |
| ------- | ---------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------- |
| A2      | `[ci]` → `[todo: ci]`                                                  | There is no CI workflow for `web/` yet; the command exists, the gate does not.                                          |
| B1      | direction written out, incl. `data → lib → domain`                     | `lib/session` (cookie names) is needed by the server API client in `data`; see `folder-structure.md` (part of ADR-010). |
| B2      | two public entry points; backend module direction                      | One mixed `index.ts` would pull server-only code into client components.                                                |
| C9      | new                                                                    | Next 16 docs: Server Components must not fetch our own Route Handlers.                                                  |
| D5, D6  | exact key shape; how the cache is dropped                              | The scaffold's keys (`["me"]`) had no organization; `invalidateQueries()` on switch showed stale data.                  |
| D11     | + no per-row lookups                                                   | Documents returned only ids in Phase 1; the tempting fix is an N+1 over HTTP (the backend now sends names).             |
| D12     | new                                                                    | Every Oakebase read is per user and must be fresh.                                                                      |
| E1      | scoped to the 25 endpoints that require a key; proxy never invents one | Verified in code: master-data writes do not accept a key; the proxy's random key hides missing per-intent keys.         |
| E2      | `If-Match` from `version`                                              | `ETag.of(version)` is the quoted version; views carry `version`.                                                        |
| F2, F2a | one refresh point                                                      | Backend revokes the whole session family on refresh-token reuse.                                                        |
| F3      | scope-aware `can()` from grants                                        | The scaffold used the flat list, which the backend documents as scope-blind.                                            |
| G2      | + 409 idempotency, 422, 428, 503                                       | These are real statuses in `GlobalExceptionHandler.statusFor`.                                                          |
| J3      | format marked `[todo]`                                                 | `pnpm format:check` fails today.                                                                                        |
| K2      | `[ci]` → `[todo: ci]`                                                  | No CI yet.                                                                                                              |

## Changes in v1.1 (Phase 2 start, 2026-09-28)

| Rule                   | Change                               | Reason                                                                                                                            |
| ---------------------- | ------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------- |
| B1, B2, B3, C3, D1, F6 | `[todo: lint]`/`[review]` → `[lint]` | Enforced in `eslint.config.mjs` (W-003); every rule has a fixture in `pnpm lint:fixtures` that proves it fires, mutation-checked. |
| C6                     | shadcn primitives excepted           | The CLI writes them; adding comments would be overwritten on the next `shadcn add`.                                               |
| J3                     | format part → `[todo: ci]`           | Enforced by `pnpm check` locally (W-001); not a lint rule.                                                                        |

## Changes in v1.2 (W-003b structure hardening, 2026-09-28)

| Rule              | Change                                                                                 | Reason                                                                                                                                                            |
| ----------------- | -------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| B1                | `components/layout` → `components/shell`; `generated` added at the bottom              | Area/object structure (`folder-structure.md`), owner approved.                                                                                                    |
| B2                | area map in `features.config.mjs`; manifests read only by the registry                 | One source for the lint and the generator.                                                                                                                        |
| B8, B9, B10       | new                                                                                    | Browser-safe entry points; registry completeness; generated objects start compliant.                                                                              |
| C5                | `[build]` → `[lint]` `[build]`                                                         | The build only catches a _missing_ guard once someone imports the file from the client; the lint catches the missing import itself.                               |
| C10, E7, F13, F14 | new, `[lint]`                                                                          | Rules 5–11 of the approved structure; each has a fixture in `pnpm lint:fixtures`, each mutation-checked (rule off → its fixtures fail).                           |
| D1, C3            | now `oakebase/no-fetch` / `oakebase/client-boundary` instead of `no-restricted-syntax` | Flat-config options do not merge across overrides, so several `no-restricted-syntax` scopes silently replaced each other; one rule id per rule removes that trap. |

## Changes in v1.3 (W-012 … W-015, 2026-09-28)

| Rule   | Change                | Reason                                                                                                                                                     |
| ------ | --------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------- |
| E1, E2 | `[review]` → `[type]` | The OpenAPI spec now marks the headers required, so openapi-fetch refuses the call without them (proven with a probe); the intent-key lifecycle is tested. |
| D5     | + `[type]`            | `useCursorList`/`cursorListOptions` accept only `AppQueryKey` (`["org", id, …]` or `["global", …]`).                                                       |

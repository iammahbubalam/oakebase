# Oakebase Web — Handbook for engineers and AI agents

**Start here.** This is the one entry point for anyone — a person, Claude, Codex, any CLI agent —
continuing the frontend with no memory of earlier sessions. It tells you what the product is, how
to run it, how we work, how the code is shaped and why, and step-by-step recipes for every kind of
screen still to build. Everything else in `docs/web/` is linked from here.

> **The standard:** production-grade, maintainable, reusable code that a stranger can change
> without fear. Correct before clever. One way to do each thing. The compiler and the linter catch
> mistakes before a human has to. If you are about to write something the codebase already has a
> building block for, stop and use the block.

---

## 0. First 15 minutes — read in this order

1. **This file** (all of it, once).
2. `docs/shared/BOARD.md` — open threads between backend and frontend. Act on any addressed to
   `frontend`. Protocol: `docs/shared/README.md`.
3. `docs/web/PROGRESS.md` — phase, what was done last, what is next.
4. `docs/web/tasks/master-tracker.md` → the task file `docs/web/tasks/W-NNN-*.md` you will work on.
5. `docs/web/architecture/coding-standards.md` — the rulebook (each rule with its enforcement).
6. `docs/web/architecture/component-design.md` — how components/config are designed + the
   catalog of every shared building block.
7. The reference code for your kind of screen (§6) — read it before writing yours.
8. **Next.js here is 16.x and differs from your training data.** Before using any Next API you are
   not sure of, read `web/node_modules/next/dist/docs/` (`proxy.ts` not middleware, async
   `params`/`searchParams`, `PageProps<"/route">` global types, typed routes).

Deeper references, when a topic comes up: `architecture/system-design.md` (overview) ·
`folder-structure.md` · `data-flow.md` · `server-client-boundary.md` · `state-and-cache.md` ·
`errors-and-recovery.md` · `auth-and-permissions.md` · `security.md` · `performance.md` ·
`ui-ux-patterns.md` · `design-system.md` · `testing-and-quality.md` · `rules.md` (reasoning behind
rule codes like D5, F3) · `api-inventory.md` (every endpoint, generated) · `decisions.md` (ADRs —
never re-decide one silently) · `BACKLOG.md` (deferred on purpose).

---

## 1. What Oakebase is

A single-tenant, multi-branch **ERP for a Bangladeshi distributor** (dairy and FMCG): catalog,
customers, suppliers, inventory with batches, purchasing (PO → goods receipt → supplier invoice →
payment), sales (order → delivery → invoice → receipt, plus quick sale and recurring templates) and
double-entry accounting. One deployment per business. Solo owner-developer who reviews everything.

- **Backend** (`core/`): Spring Boot 4, Java 25, PostgreSQL 18. Built by a separate session; its rules
  are in the root `CLAUDE.md`. **The backend decides everything; the frontend shows it and never
  re-implements a business rule as the authority** — it may _mirror_ a rule to hide impossible
  buttons, and must handle the backend refusing anyway.
- **Frontend** (`web/`): Next.js 16 App Router (server components first), React 19 + React
  Compiler, TanStack Query 5, openapi-fetch with generated types, zod/mini, react-hook-form,
  shadcn on Base UI, Tailwind 4, Vitest, Playwright. pnpm.

### Backend facts the UI must honour

| Fact                                                                                        | Consequence in the UI                                                                     |
| ------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------- |
| Money/quantities are **decimal strings** in JSON (`"1250.0000"`)                            | Never `Number()` them for maths; `domain/decimal.ts`, `MoneyText`                         |
| Every entity id is a UUIDv7; every record belongs to an organization                        | Organization comes from the URL (`/[org]/…`), never from a form                           |
| Master data has `version`; `PUT` needs `If-Match: "<version>"` and replaces **every** field | `ifMatch(version)`; body typed `EveryField<Request>`; 412 → stale banner                  |
| Document writes **require** `Idempotency-Key`; master-data creates accept it                | `useApiMutation` passes one key per user intent                                           |
| State changes are commands (`POST /customers/{id}/convert`), not `PATCH status`             | One button per legal command, from a mirrored transition table                            |
| Master data is archived, never deleted; ledgers are append-only (corrections = reversals)   | No delete buttons; "Reverse" is a document command                                        |
| One error shape `{code, message, correlationId, details[]}`; codes `MODULE.CONDITION`       | Branch on `code`/`category`, never on `message`; catalog `docs/core/api/error-catalog.md` |
| Out-of-scope records are 404, same as nonexistent                                           | "Not found, or not available to you." — never "forbidden"                                 |
| Permissions are `permission @ scope` (organization / branch / warehouse)                    | `can(session, Permission.X, scope)` with the record's real scope                          |
| Lists are cursor-paged (`items`, `nextCursor`), no totals, no page numbers                  | `useCursorList` + "Load more"                                                             |
| Every document has `occurredAt` (business time) separate from `createdAt`                   | Date + time entry in the organization's timezone                                          |

---

## 2. Run it

```bash
# Backend — from the repo root, on a THROWAWAY database (never the owner's dev database)
make up                                         # Postgres in Docker
docker exec oakebase-postgres psql -U oakebase -c "CREATE DATABASE oakebase_web_<name>;"
POSTGRES_DB=oakebase_web_<name> BOOTSTRAP_ADMIN_PASSWORD=<choose> make run      # :8080
DEMO_ADMIN_PASSWORD=<same> make demo            # optional demo company "DEMO"

# Web — from web/
export PATH=$HOME/.local/bin:$PATH              # pnpm location on the owner's machine
cp .env.example .env.local                      # OAKEBASE_API_URL only, no secrets
pnpm install && pnpm dev -p 3001                  # :3001 (or `make dev` from the repo root), sign in as admin
```

- Store the throwaway admin password in **`web/e2e/.auth/throwaway-admin.pw`** (git-ignored) so the
  next session can find it. The current throwaway DB and what is in it are named in
  `docs/web/change-log.md` (newest entry mentioning it). Never put a password in a committed file.
- **Start long-running servers in the background** (they take a while; do not block the session on
  them) and **stop every server/build you started when you are done**, unless the owner says they
  are watching it side by side.
- Tell the owner what data you created in the throwaway DB.

### Commands you will run

| Command                                                              | When                                                                                                                                                             |
| -------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `pnpm check`                                                         | Before calling anything done. Lint (incl. architecture rules), lint fixtures, generator self-test, typecheck, unit tests, format, API/permission/inventory drift |
| `pnpm build`                                                         | After `check`, for any change to routes or client code                                                                                                           |
| `OAKEBASE_E2E_PASSWORD=$(cat e2e/.auth/throwaway-admin.pw) pnpm e2e` | Against running web + backend. All suites green; a new screen adds its journey                                                                                   |
| `pnpm budget`                                                        | After `pnpm build`: client JavaScript per page against its budget (also in CI)                                                                                   |
| `pnpm audit:check`                                                   | Before a release and in CI: production dependencies, high severity and above. Fix by upgrading; a finding is accepted only with an ADR                           |
| `pnpm gen:api`                                                       | Backend changed its API (a `CONTRACT` thread says so). Then fix what no longer compiles                                                                          |
| `pnpm gen:permissions`                                               | Backend added/renamed a permission                                                                                                                               |
| `pnpm api:inventory`                                                 | After `gen:api`, refreshes `docs/web/architecture/api-inventory.md`                                                                                              |
| `pnpm new:object <area>/<object> --view <XxxView> [--route /path]`   | The start of every new screen                                                                                                                                    |
| `pnpm exec prettier --write src e2e`                                 | Format code. **Never run prettier over `docs/`** — it reflows every Markdown table in the repo                                                                   |

---

## 3. How we work (non-negotiable)

1. **One task at a time**, from `master-tracker.md`, dependencies DONE/REVIEW first.
2. **Plan before code.** Re-read the task file and the backend endpoints (`api-inventory.md`, and the
   controller/request record in `core/` when unsure — the code wins over any doc). For a new
   screen or a new shared pattern, present the structure and data flow briefly and **wait for the
   owner's OK**, unless the owner has told you to continue through a batch.
3. **Announce deviations before acting.** A task file that disagrees with the backend, a rule you
   think is wrong, a design decision → say so; record decisions as an ADR in `decisions.md`.
4. **Backend missing something** → open a thread in `docs/shared/` (never fake data, never
   paper over it); mark the task BLOCKED; continue with independent work.
5. **Edit only `web/`, `docs/web/` and `docs/shared/`.** Never the backend's code or docs.
6. **Verify like a user**: run it, click it in a real browser at desktop and phone width (390 px),
   not just the tests.
7. **Report** after each task: what changed, how the owner checks it by hand (URL, clicks, expected
   result), what data you created, what is next. Then stop.
8. **Commits:** never commit unless the owner says so ("commit it"). Propose the message and the
   exact files, then stop. **No AI attribution anywhere** — no `Co-Authored-By`, no trailer.
   Frontend commits are separate from backend commits. Do not stage files you did not change.
9. **Definition of done** = `coding-standards.md` §11. A task is DONE only after the owner verified
   it by hand; until then it is REVIEW.

---

## 4. The shape of the code

```
web/src/
├── app/                     routes only. (auth)/login, (app)/[org]/… Thin pages: params → loaders → component
├── features/<area>/         one folder per backend module (catalog, customer, inventory, sales, …)
│   ├── manifest.ts          the area's menu entries (read by the shell through features/registry.ts)
│   ├── index.ts             browser-safe public surface (components, schema defaults)
│   ├── server.ts            server-only public surface (loaders, policies, filter schemas)
│   └── <object>/            one business object (products, customers, sales-orders …)
│       ├── loaders.ts       server reads (serverApi), page-1 prefetch            [server-only]
│       ├── queries.ts       browser reads (api) for load-more/lookups
│       ├── mutations.ts     every write: useApiMutation hooks
│       ├── keys.ts          cache keys (orgKey)
│       ├── mappers.ts       backend view → screen shapes (Row, Detail)
│       ├── schemas.ts       URL filters, form schema, form ↔ request, error→field map
│       ├── policies.ts      can<Verb><Thing>(session, …) permission checks
│       ├── <other>.ts       pure domain helpers of this object (stage.ts, phone.ts) + tests
│       └── components/      server components + *.client.tsx leaves
├── components/ui|shell|patterns   primitives · app frame · shared Oakebase patterns
├── data/api|query|forms|session    how data moves (clients, cache, mutations, forms, session)
├── domain/                  business rules & formats with no React (access, money, decimal, datetime, code, status)
├── lib/                     plumbing (config, errors/describe, url, session cookies)
└── generated/               written by scripts only (schema.d.ts, openapi.json, permissions.ts)
```

**Imports flow down only:** `app → features → components (patterns → shell → ui) → data → lib →
domain → generated`. Areas import each other only through `index.ts`/`server.ts` and only in the
backend's module direction (`web/features.config.mjs`) — `sales` and `purchasing` never meet. ESLint
enforces all of it; do not disable a rule to get past it.

### Data flow in one picture

```
READ (first paint)  page.tsx ─ attempt(loadWorkspace) ─ attempt(loadXScreen) ─► serverApi ─► Spring
                        └─ prefetched(...) → <HydrationBoundary> → client table reads the same cache key
READ (more/lookup)  client component ─ useCursorList / queries.ts ─► api ─► /api/backend proxy ─► Spring
WRITE               client form/button ─ mutations.ts (useApiMutation: Idempotency-Key, If-Match)
                        ─► api ─► proxy ─► Spring ─► invalidate keys (+ router.refresh() for server parts)
ERRORS              ApiError{status, code, category, details, correlationId}
                        loaders: attempt() → 404 page / login / <ErrorState>
                        forms:   useSubmitForm → field errors / StaleBanner / <FormError>
                        buttons: toast(describe(error).title), special codes handled by name
```

---

## 5. Engineering principles (the "why" behind every rule)

1. **Make the correct path the easiest path.** Every recurring need has one building block
   (catalog: `component-design.md` §5). If two screens solve the same thing differently, one is a bug.
2. **Types are the contract.** Backend shapes come only from `generated/schema.d.ts`. Enums are
   described by `satisfies Record<Enum, …>` maps and exhaustive `switch` with `never`. When the
   backend changes, `pnpm gen:api` + `tsc` lists every place to update.
3. **Configuration is typed data, not props.** See `component-design.md` §1: meta maps, decision
   functions, registries, composition, headless hooks — in that order.
4. **Server first, client at the leaves.** Pages and layouts are server components; interactivity is
   the smallest `*.client.tsx` leaf. Less JavaScript, fewer states, simpler security.
5. **The backend decides; the UI hides and explains.** Mirror rules only to hide impossible actions;
   always handle the refusal (refresh + say what happened).
6. **Expected failures are values, bugs are exceptions.** `attempt()` in loaders; `useSubmitForm`
   in forms; `describe()` for words. Never show `error.message`; show the correlation id for
   unexpected errors.
7. **Never lose the user's work.** Failed saves keep the form values; failed "load more" keeps the
   rows; filters live in the URL so refresh/back keep them.
8. **Exactness.** Money and quantities are decimal strings and BigInt maths; dates are shown in the
   organization's timezone; never guess a timezone or currency (show UTC / no symbol and open a
   shared-channel thread instead).
9. **Small, honest files.** One responsibility per file; comments say _why_ (a backend behaviour, a
   rule code, a trade-off), never _what_. No dead code, no speculative abstraction, no `utils.ts`.
10. **Tests prove behaviour, the owner proves correctness.** Unit-test every pure decision; component-
    test what the user sees; e2e every journey against the real backend. Green is necessary, not
    sufficient.

---

## 6. Recipes

Reference implementations to read first:

| Kind of screen                                                                          | Read this                                                                                                 |
| --------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------- |
| Big record: list → detail → create/edit pages, lifecycle + state commands, phone lookup | `features/customer/customers/**`, routes `app/(app)/[org]/customers/**` (newest, uses every shared block) |
| Big record with sub-resources (conversions, price)                                      | `features/catalog/products/**`                                                                            |
| Small master data: list + dialog form                                                   | `features/catalog/categories/**` (also `units`, `tax-codes`)                                              |
| Per-row permissions by branch/warehouse scope                                           | `features/organization/branches/**`, `warehouses/**`                                                      |
| Single settings record (no list)                                                        | `features/organization/company/**`                                                                        |

### R1 — A new list screen

1. `pnpm new:object <area>/<object> --view <XxxView> --route /<path>` (area must exist in
   `features.config.mjs`). It writes `keys.ts`, `mappers.ts` (+ test), the page component and the
   route (`page.tsx`, `loading.tsx`, `error.tsx`).
2. `mappers.ts`: a `XxxRow` type with only what the table shows; `toXxxRow(view)`; test it.
3. `schemas.ts`: `XXX_FILTERS` (`q`, enums) for `parseSearchParams`; export `XxxFilters`.
4. `keys.ts`: `all(orgId)` and `list(orgId, filters)` — filters inside the key, empty ones omitted.
5. `loaders.ts` (`import "server-only"`): private `loadXxxPage(orgId, filters, cursor, limit)` via
   `serverApi` + `unwrap` → `{items: map(toXxxRow), nextCursor}`; exported
   `loadXxxScreen(orgId, filters)` = `prefetched(c => prefetchCursorList(c, key, page))`.
6. `queries.ts`: `fetchXxxPage(orgId, filters): FetchPage<XxxRow>` — same call through `api`.
7. `components/xxx-table.client.tsx`: `useCursorList(key, fetchXxxPage(...))` → error → `ErrorState`;
   empty → `EmptyState` (different text when filtered); table from `components/ui/table`;
   `LoadMoreFooter`. Enums through meta maps + `StatusBadge`.
8. `components/xxx-page.tsx` (server): `PageHeader` (+ "New" link when `canManage`), `SearchBox`,
   filter links, `<HydrationBoundary state={state}>` around the table.
9. `server.ts` / `index.ts` of the area export the loader / the page; route `page.tsx` = the
   customers route shape (`attempt(loadWorkspace)` → `parseSearchParams` → `attempt(loadXxxScreen)`
   → `ErrorState` or the page). Add `export const metadata = { title }`.
10. `manifest.ts`: add the menu entry (href, label, icon, permission, description).

### R2 — Small master data (≤ ~6 fields): list + dialog

Follow `catalog/categories`: `XxxForm` (client) inside `FormDialog` (`children={(close) => <XxxForm onDone={close} />}`),
`useCreateXxx`/`useUpdateXxx` in `mutations.ts`, `StaleBanner` that invalidates the list and closes,
row actions (`Edit` dialog + `LifecycleButton size="xs"`). Toast on success.

### R3 — Big record: detail + create/edit pages

Follow `customer/customers`:

- `mappers.ts`: `XxxDetail` (all shown fields + `version` + fields the form must carry over).
- `loaders.ts`: `loadXxx(orgId, id)` — if `view.organizationId !== orgId` throw
  `new ApiError(404, {code: "XXX.NOT_FOUND"})` (another organization's record reads as not found).
- `schemas.ts`: form schema from `data/forms/fields.ts` builders (all inputs are strings);
  `XXX_FORM_FIELDS = Object.keys(schema.def.shape)`; `XXX_ERROR_FIELDS`; `toXxxRequest(values, keep):
EveryField<UpdateXxxRequest>` (empty input → `undefined` via `orNone`; carry over fields the form
  does not show); `xxxFormDefaults(detail?)`. Unit-test the round trip.
- `mutations.ts`: create (`Idempotency-Key`, `normalizeCode`), update (`If-Match`, `refresh: true`),
  status (archive/activate), commands.
- `components/xxx-detail.tsx` (server): breadcrumb, `PageHeader` (Edit link when allowed and not
  archived), badges, `DetailSection`/`DetailField`, `MoneyText`/`DateTimeText` with the org's
  currency/timezone, and a small client `XxxActions` for commands + `LifecycleButton`.
- `components/xxx-form.client.tsx`: one form for create and edit — `useForm` + `zodResolver` +
  `useSubmitForm`; `StaleBanner`, `FormError`, `fieldset`s with `legend`, `FormField` per control,
  `CodeInput` on create / `FixedCode` on edit, `FormActions` with `cancelHref`; `onSuccess` →
  `router.push(detail)`.
- Routes: `[id]/page.tsx`, `new/page.tsx` and `[id]/edit/page.tsx` — check the policy first
  (`NoPermission`), and redirect an archived record's edit URL to its detail.

### R4 — State machine / commands on a record

1. Command type + labels map (`{label, done}` `satisfies Record<Command, …>`).
2. Pure `xxxCommands(status, …): Command[]` mirroring the backend's transition table — cite the Java
   class; exhaustive `switch`; unit test every state.
3. `STATUS_PATHS satisfies Record<Command, path>` + one `useXxxCommand` hook (`refresh: true`).
4. Buttons from the function. Irreversible/consequential ones go through `ConfirmDialog` with a verb
   label and a sentence of consequence. On the backend's "invalid transition" code: `router.refresh()`
   - an info toast ("already changed — showing it now").

### R5 — A document with lines (orders, receipts, invoices) — proven by the purchase order form (W-054) and the receive form (W-055)

Reference code: `features/purchasing/orders/components/order-form.client.tsx` (free lines) and `features/purchasing/receipts/components/receive-form.client.tsx` (lines pre-filled from another document); plan `plans/D1-purchasing-create-flow.md`. In addition to the points below: pickers are `OptionPicker` (type-ahead), totals are shown live and exact, the next step of the business chain is the primary button on the page the user lands on, and a pure `schemas.ts` holds the validation, the exact totals and the request builder (all unit-tested).

- Lines with `useFieldArray`; each line's quantity/price are **strings**; live totals with
  `lineTotal` + `addDecimals` (BigInt) — never `Number`.
- `occurredAt`: `<input type="datetime-local">` ⇄ instant via `toLocalInput`/`fromLocalInput` in the
  organization's timezone; default "now".
- Create: `Idempotency-Key` **required** — `useApiMutation` keeps one key per open form, so a retry
  after a network error replays instead of duplicating.
- Line-level backend errors (`details[].field = "lines[2].quantity"`) map to `lines.2.quantity`
  automatically (`toFormPath`) — include `"lines"` in the form's field list.
- After create, navigate to the document's page; commands (confirm, cancel, close, reverse) per R4.
- Documents are not edited after confirmation; corrections are reversing documents.
- Pickers (customer, product, warehouse) load option lists **once** on the server and pass them as
  `{id, label}` arrays — never one request per row (rule D3). If a list is too big for that, open a
  shared-channel thread for a search endpoint rather than inventing one.

### R6 — Show a new enum / status

Type from the generated schema → meta map `satisfies Record<…, StatusMeta>` in the object folder
(or `domain/` if two areas share it) → `<StatusBadge {...META[value]} />`. Never a label inline.

### R7 — Handle a new backend error code

Look it up in `docs/core/api/error-catalog.md`. Belongs to a form field → add to `XXX_ERROR_FIELDS`
with the catalog's wording. Needs special behaviour on a button → branch on `error.code` after
`isApiError(error)`. Everything else is already covered by `describe()` (by category).

### R8 — Gate an action by permission

Add `canVerbThing(session, orgId | scope)` to `policies.ts` using `can(session, Permission.X, scope)`
with the record's **real** scope (branch-level records pass `{type: "BRANCH", id, organizationId}`).
Compute in the page, pass a boolean down. The backend still checks; a 403/404 is handled like any
error.

### R9 — An end-to-end journey

`web/e2e/<area>.spec.ts`, serial mode; `beforeAll` creates **its own organization** with
`Backend.signedIn().createOrganization(uniqueCode(), …)` and the data it needs through the proxy;
locate by role/label/text (what a user sees); assert the visible outcome, not internals; wait for
the URL after navigation clicks. Never depend on demo data. Add helpers to `e2e/support/backend.ts`.

### R10 — A new area (backend module with no folder yet)

Area must already be in `features.config.mjs` (it mirrors the backend module map). Create
`features/<area>/manifest.ts` (+ register in `features/registry.ts` if not listed), then R1. An area
the config does not know → ask the owner first; it changes the dependency graph.

### R11 — A new shared pattern

Only on its second real use. Checklist: `component-design.md` §6.

---

## 7. Quality gates per task (self-review before you report)

- [ ] Scope of the task file fully built, or the gap written into the task file.
- [ ] Every new file in the right folder with the fixed name; nothing in a new "misc" place.
- [ ] No backend field read in JSX (mappers); no enum label inline (meta maps); no `Number` on money.
- [ ] Every write: `invalidates` declared; `refresh: true` when server-rendered parts show it;
      `If-Match` on `PUT`; `Idempotency-Key` on creates/documents.
- [ ] Every async view: loading, empty (honest wording), error with retry, success, no-permission.
- [ ] Buttons hidden by `can()` with the right scope; organization only from the route.
- [ ] Keyboard: everything reachable; focus to first error; dialogs trap focus; labels on all inputs.
- [ ] 390 px wide: no horizontal page scroll (`document.documentElement.scrollWidth === 390`).
- [ ] Unit tests for every pure function you added; e2e journey for a new screen.
- [ ] `pnpm check` ✓ · `pnpm build` ✓ · `pnpm e2e` ✓ · checked in the browser by eye.
- [ ] Docs: task file (Status REVIEW + completion notes), `master-tracker.md`, `PROGRESS.md`,
      `change-log.md` for structural changes, `decisions.md` for decisions, `component-design.md`
      §5 for a new building block, `docs/shared/` thread for anything the backend owes.
- [ ] Report to the owner with manual check steps and the proposed commit — then stop.

---

## 8. Traps that already cost time here

| Trap                                                                                                                                                                                                                                                 | What to do                                                                                                                                                                                                                                                                                 |
| ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `typedRoutes`: a template-string href does not type-check                                                                                                                                                                                            | Build links with `orgPath(slug, path)`; a justified `as Route` only inside a URL helper                                                                                                                                                                                                    |
| React Compiler lint: `form.watch()`, `setState` in an effect, reading a ref in render, `Date.now()` in render                                                                                                                                        | `useWatch`; derive during render; callback ref; module-level clock helper                                                                                                                                                                                                                  |
| Production hides thrown error messages from `error.tsx`                                                                                                                                                                                              | Expected failures via `attempt()` → `<ErrorState>`                                                                                                                                                                                                                                         |
| Wrapping every error swallowed Next's internal redirect/dynamic signals                                                                                                                                                                              | Only fetch failures are wrapped (`isFetchFailure`, ADR-030); never catch-all around Next APIs                                                                                                                                                                                              |
| A comment containing `*/` inside a JSDoc block                                                                                                                                                                                                       | Breaks parsing — rephrase                                                                                                                                                                                                                                                                  |
| Running prettier on `docs/`                                                                                                                                                                                                                          | Reflows ~100 Markdown files; format `src e2e` only                                                                                                                                                                                                                                         |
| Editing a file by string replacement after prettier reflowed it                                                                                                                                                                                      | Re-read the file first; match what is on disk                                                                                                                                                                                                                                              |
| Playwright: `<option>` text is never "visible"                                                                                                                                                                                                       | `locator("option:checked")`                                                                                                                                                                                                                                                                |
| Playwright: Chrome's timezone list has `Asia/Calcutta`, not `Asia/Kolkata`                                                                                                                                                                           | Test with a zone both agree on (`Asia/Dubai`)                                                                                                                                                                                                                                              |
| `MoneyText` renders the amount twice (visual + `sr-only` "50,000.00 BDT")                                                                                                                                                                            | Assert the sr-only text: `getByText("50,000.00 BDT")`                                                                                                                                                                                                                                      |
| Clicking a link then asserting immediately races the navigation                                                                                                                                                                                      | `await page.waitForURL(...)` first                                                                                                                                                                                                                                                         |
| A screenshot right after `goto` in dev shows the loading skeleton                                                                                                                                                                                    | Wait for the heading (`getByRole("heading", {level: 1})`)                                                                                                                                                                                                                                  |
| The shared sign-in rate limit tripped every user                                                                                                                                                                                                     | Server calls forward the caller's address (ADR-033) — keep `clientHeaders`                                                                                                                                                                                                                 |
| A big client import in an entry page blew the JS budget                                                                                                                                                                                              | No zod on login; `"sideEffects": ["*.css"]` stays; check budgets (ADR-034)                                                                                                                                                                                                                 |
| Long blocking server starts annoyed the owner                                                                                                                                                                                                        | Start servers in the background; never sleep-wait in the foreground                                                                                                                                                                                                                        |
| Customer **stage** `INACTIVE` vs record **status** `ARCHIVED`                                                                                                                                                                                        | Different things: stage is the pipeline, status is lifecycle. Both exist on one customer                                                                                                                                                                                                   |
| A date or id filter sent raw to the backend: `from`/`to` are date-times, ids are UUIDs, so `2026-10-01` or a typed fragment returned 400 and the page became an error                                                                                | URL holds plain dates/UUIDs: declare them with `dateParam()` / `idParam()` (`lib/url/filter-fields.ts`), convert once in the route with `dateRangeToInstants(filters, organization.timezone)`; `to` is inclusive so it becomes the end of that day. Use `<DateRangeFilter>` for the inputs |
| A filter bar rendered only when the data loaded, so a failing filter hid its own undo                                                                                                                                                                | Render the bar first, put `<ErrorState>` where the list would be                                                                                                                                                                                                                           |
| `SALES.PRICE_REQUIRED` is a 400, not a 404; React Hook Form marks `append`ed rows dirty; the backend marks nothing on a reversed delivery/receipt (the reversal is a second document pointing back)                                                  | Handle the 400 as "no price"; track price origin explicitly; find the link with `reversalLinkOf`                                                                                                                                                                                           |
| `pkill -f ...` inside a command killed the shell running it (exit 144)                                                                                                                                                                               | Stop servers by listening port (`ss -ltnp`), never `pkill`                                                                                                                                                                                                                                 |
| A safety behaviour (organization check in a loader, `invalidates` in a mutation) had no test: removing it left every test green                                                                                                                      | Prove it with a test that fails without it — `features/org-scope.test.ts` (add the loader to `cases`), `mutation-invalidation.test.ts` (add the expected keys to `STALE_AFTER` for a document write). Guards fail on a new loader/mutation that skips the rule                             |
| A wait loop `until grep -q X file` with no timeout ran for hours after the process feeding it was killed                                                                                                                                             | Every wait has a timeout; check the process is alive, or wait on the tool's own completion                                                                                                                                                                                                 |
| A form button disables only after React re-renders, so a double click sent two requests                                                                                                                                                              | `useSubmitForm` ignores a submit while one runs (do not add per-form guards); the Idempotency-Key is still the backstop                                                                                                                                                                    |
| A child component that receives the `form` object and reads `form.formState.errors` showed no errors in the browser (unit tests passed): the React Compiler skips re-rendering a child whose props did not change, and the form object never changes | Inside such a child subscribe explicitly: `useFormState({ control: form.control })` / `useWatch`. Only an e2e run catches this — keep one e2e that submits an invalid form for every shared form part                                                                                      |
| Every e2e test now fails on a Content-Security-Policy violation; a new screen that loads or injects something from elsewhere breaks the suite                                                                                                        | Fix the screen (self-hosted, no third-party origin); the policy is in `lib/security/csp.ts` (ADR-038). Pages must stay dynamic: a prerendered page has no nonce                                                                                                                            |
| e2e spec text collides with a filter `<option>` ("Active", "Received")                                                                                                                                                                               | Scope the assertion to `getByRole("table")`                                                                                                                                                                                                                                                |
| The backend's `target/classes` is recompiled by the backend session while you test                                                                                                                                                                   | Run e2e against a stable jar built from a git worktree of HEAD (`mvn package -DskipTests`, `java -jar`), not `make run`                                                                                                                                                                    |
| A finished screen nobody could reach (the direct-purchase form had no link)                                                                                                                                                                          | Every new route gets a button/link on the page the user is on before it; the e2e journey starts from the list, not from the URL                                                                                                                                                            |

---

## 9. Glossary

| Term                      | Meaning here                                                                      |
| ------------------------- | --------------------------------------------------------------------------------- |
| Organization / org slug   | The business entity; its lower-cased code is the first URL segment (`/demo/…`)    |
| Branch, warehouse         | Scopes below the organization; warehouses hang off the organization, not a branch |
| Grant / scope             | A permission held at one organization, branch or warehouse                        |
| Intent key                | The `Idempotency-Key` one user action keeps across retries                        |
| Stale (412)               | Someone saved the record after you opened it; reload, re-apply                    |
| Archive / activate        | Lifecycle of master data; archived records cannot be used on new documents        |
| Cursor                    | Opaque "next page" token; never parsed or built by the UI                         |
| Meta map                  | `Record<Enum, {label, tone}>` that is the only place an enum gets words           |
| Policy                    | `can<Verb><Thing>()` in the object's `policies.ts`                                |
| Loader / query / mutation | Server read / browser read / browser write of one object                          |
| Area / object             | Backend module folder / one business object inside it                             |
| Shared channel            | `docs/shared/` — where backend and frontend sessions talk                         |

## Running the whole stack (dev and prod)

Two independent stacks, driven by `make` from the repository root (details in the `Makefile` and `scripts/stack.sh`):

|      | backend              | web                                 | database                      | env files                                  |
| ---- | -------------------- | ----------------------------------- | ----------------------------- | ------------------------------------------ |
| dev  | :8080                | :3001 (`next dev`)                  | `oakebase_dev`                | `env/backend.dev.env`, `env/web.dev.env`   |
| prod | :8081 (prod profile) | :3002 (`next build` + `next start`) | `oakebase_prod`, its own role | `env/backend.prod.env`, `env/web.prod.env` |

`make env-init` (once) · `make dev` / `make prod` · `make status` · `make stop` · `make restart-dev` · `make logs-dev-be` ·
`make psql-dev` · `make db-backup ENV=prod` · `make web-gates` (check, build, budget, audit, end-to-end in one command; `make web-e2e ARGS="e2e/x.spec.ts"` for one file). The env files are real and git-ignored (`env/*.env`); pids, logs and the jar
each stack runs are in `.run/`. Playwright e2e still uses its own throwaway setup, not these stacks.

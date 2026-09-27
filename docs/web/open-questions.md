# Open questions

Each question: what I found · evidence · why it matters · options (recommendation first) · the
decision needed · status. Answers go to `decisions.md` as an ADR, and the affected documents and
tasks are updated. A decided question is not re-asked.

**Q-01 … Q-20** are for the owner. **Q-B01 … Q-B09** are backend gaps the owner carries to the
backend chat.

---

## Owner decisions — design (these block the foundation tasks)

### Q-01 — How server data and client interactivity meet
- **Found:** the scaffold loads everything in the browser after the page loads
  (`existing-web-audit.md` → main finding).
- **Why it matters:** decides the data layer every screen is built on; changing it later means
  rewriting every screen.
- **Options:** **(a) server loaders + TanStack prefetch/hydrate for interactive lists, pure Server
  Components for read-only views, mutations through the proxy** · (b) Server Actions + refresh, no
  client cache · (c) server first page as props + TanStack for later pages.
- **Recommendation:** (a) — one owner per piece of data, "load more" works naturally, one typed
  path and error model for every call. Full comparison: `server-client-boundary.md`.
- **Decision needed:** a, b or c. · **Status:** OPEN · blocks W-012, W-013, W-014.

### Q-02 — Where the session is refreshed
- **Found:** refresh happens only in the `/api/backend` route (`route.ts:54-66`). Server Components
  cannot set cookies while rendering (`cookies.md`). The backend revokes the whole session if a
  refresh token is presented twice.
- **Options:** **1. in `proxy.ts`, for pages and proxy calls alike** · 2. redirect to a refresh
  route on expiry · 3. keep it in the route only (forces client-side loading).
- **Recommendation:** 1 — one refresh point, one single-flight map. Detail:
  `auth-and-permissions.md` → Q-02.
- **Decision needed:** 1, 2 or 3. · **Status:** OPEN · blocks W-009.

### Q-03 — Folder structure (and the client-file naming convention)
- **Found:** the scaffold has `lib/api`, `lib/server`, `lib/session`, `components/app-shell`,
  `components/states` — no feature folders, nothing enforcing boundaries.
- **Proposal:** `folder-structure.md`, including one deviation from the MASTER_PROMPT sketch
  (`data → lib → domain`, reason given) and client files named `*.client.tsx`.
- **Options for naming:** **`*.client.tsx`** (visible in every import and file list) · a `client/`
  subfolder per feature · no convention (the directive only).
- **Decision needed:** approve the tree (or say what to change) and the naming. · **Status:** OPEN ·
  blocks W-002.

### Q-04 — Which lint mechanism enforces the import boundaries
- **Found:** `eslint-plugin-import` already ships inside `eslint-config-next@16.3.6` (its
  `dependencies`), so `import/no-restricted-paths` (zones) and `import/no-cycle` are available with
  **no new dependency**.
- **Options:** **use the bundled `import/` rules + core `no-restricted-imports`/`no-restricted-syntax`**
  · add `eslint-plugin-boundaries` (new dev dependency, nicer messages) · review only.
- **Decision needed:** which. · **Status:** OPEN · blocks W-003.

### Q-05 — Where the selected organization lives
- **Found:** in `localStorage` (`workspace.tsx:24`) — invisible to the server, shared by all tabs.
- **Options:** **URL segment by organization code (`/main/catalog/products`)** · a cookie ·
  `localStorage` (today).
- **Recommendation:** URL — the server always knows it, links are shareable, two tabs cannot
  interfere, cache keys separate naturally. Codes never change (`UpdateOrganizationRequest` has no
  `code`). Detail: `auth-and-permissions.md` → Q-05.
- **Decision needed:** which. · **Status:** OPEN · blocks W-011, W-023.

### Q-12 — zod in the browser
- **Found:** zod 4 is 110 KiB gzip of the login page's 312 KiB (measured).
- **Options:** **`zod/mini` in client code** (same package, much smaller API surface) · no schema
  library in client forms (react-hook-form rules), zod only on the server · accept the size.
- **Decision needed:** which. · **Status:** OPEN · affects W-017, W-024.

### Q-17 — Next.js "Cache Components"
- **Found:** `cacheComponents` is off. Turning it on changes the rendering model (prerendered
  shells, `'use cache'`, Activity-preserved state across navigations — `cacheComponents.md`).
- **Options:** **off for V1** (every Oakebase page is per-user and dynamic anyway; less to learn;
  no risk of caching authenticated data) · on.
- **Decision needed:** confirm off. · **Status:** OPEN.

---

## Owner decisions — product (these shape screens; needed before the tasks that use them)

### Q-06 — Who uses which screens every day, and what each sees first
- **Why it matters:** the home screen, the menu order and which screens get the most polish.
- **Options to react to:** owner/admin → home overview; accountant → journal/trial balance; sales
  counter → quick sale; warehouse → stock adjustments/transfers/receipts.
- **Decision needed:** the roles you actually have and their first screen. · **Status:** OPEN ·
  affects W-023, W-025.

### Q-07 — Which screens must work on a phone or tablet
- **Recommendation:** desktop-first; **quick sale** and **stock check** also on phone.
- **Decision needed:** the list. · **Status:** OPEN · affects W-066, W-052.

### Q-08 — First run: "complete your company details" for the seeded `MAIN` organization
- **Found:** migration V3 seeds "Main Organization"; the admin is meant to rename it through the API.
- **Recommendation:** yes — when the only organization still has the seeded name, the home page
  shows a banner leading to the company-details form (not a blocking wizard).
- **Decision needed:** yes/no, banner or blocking step. · **Status:** OPEN · affects W-035.

### Q-09 — What the home screen shows
- **Constraint:** only what the backend provides (no invented metrics; reporting is deferred).
- **Options:** **module shortcuts filtered by permission + "today's due deliveries" for sales users
  (`GET /recurring-order-templates/due`)** · shortcuts only · redirect straight to the user's first
  screen (Q-06).
- **Decision needed:** which. · **Status:** OPEN · affects W-025.

### Q-10 — Where client errors are reported
- **Options:** **nothing in V1 beyond the browser console + the correlationId the user can quote**
  (the backend logs every server-side failure with it) · a small Next.js route that writes to the
  server log · an external service (new dependency, data leaves the machine).
- **Decision needed:** which. · **Status:** OPEN · affects W-080.

### Q-11 — Money display and live totals
- **Options for format:** **`৳ 1,23,456.00` (Bangla/Indian grouping, `Intl.NumberFormat("en-IN")`)**
  · `1,234,567.00` (international grouping) · with or without the ৳ sign in tables.
- **Live totals in forms** (e.g. a sales-order line total while typing) need exact decimal
  arithmetic → a decimal library (new runtime dependency, needs your yes) — or show totals only
  after the backend returns them.
- **Decision needed:** format; live totals yes/no. · **Status:** OPEN · affects W-020, W-062.

### Q-13 — Date/time display, and whether users enter a time for business events
- **Found:** documents carry `occurredAt` (an instant); organizations have a timezone.
- **Options:** display **`27 Sep 2026, 14:05`** (organization timezone) · `27/09/2026 14:05`;
  entry: **date + time, defaulting to now** · date only (time = now or noon).
- **Decision needed:** both. · **Status:** OPEN · affects W-020.

### Q-14 — Bangla and dark mode stay deferred?
- **Recommendation:** yes (both in `BACKLOG.md`); all user-facing strings still come from the
  component that owns them, so translation later is a sweep, not a rewrite.
- **Decision needed:** confirm. · **Status:** OPEN.

### Q-15 — Visual direction
- **Options:** **dense/compact (typical ERP: 32 px controls, 36–40 px table rows)** · spacious
  (48 px rows, more whitespace). Brand colour and logo, if any.
- **Decision needed:** density; brand colour/logo or neutral. · **Status:** OPEN · affects W-016.

### Q-16 — CI for the web app
- **Recommendation:** add `.github/workflows/web.yml` next to `core.yml`: `pnpm check`,
  `gen:api:check`, build, JS budget, audit — on changes under `web/`.
- **Decision needed:** yes/no. · **Status:** OPEN · affects W-082.

### Q-18 — Content Security Policy
- **Options:** **nonce-based CSP via `proxy.ts`, report-only for the first release** (our pages are
  dynamic anyway, which nonces require — `content-security-policy.md`) · a static CSP header without
  nonces (needs `'unsafe-inline'` for scripts) · none for V1.
- **Decision needed:** which. · **Status:** OPEN · affects W-079.

### Q-19 — Deployment shape for V1
- **Assumption to confirm:** one Next.js instance, behind the same reverse proxy as Spring, TLS at
  the proxy. The refresh single-flight is per process; more instances need sticky sessions or the
  backend grace window (Q-B09).
- **Decision needed:** confirm or describe the target. · **Status:** OPEN.

### Q-20 — Frontend review agents (proposed, not created)
- **Found:** the backend has auditing agents in `.claude/agents/`; none looks at `web/`.
- **Proposal (create only after a yes):**
  1. **`web-architecture-reviewer`** — checks a diff against `folder-structure.md`,
     `server-client-boundary.md`, `data-flow.md` and `api-inventory.md`. Catches what a normal
     review misses: a whole backend object passed as a client prop; a query key without the
     organization; a document write without a per-intent `Idempotency-Key`; a master-data `PUT`
     without `If-Match`; an endpoint, field or permission that is not in `openapi.json` / the
     catalog; a `[lint]` tag in `rules.md` that no rule actually enforces.
  2. **`web-security-reviewer`** — route handlers, `proxy.ts`, cookies, redirects, env vars,
     caching of authenticated data, logging. Catches: a new route handler without the Origin
     check; server-only code reaching a client leaf through a re-export; an authenticated read
     given a cache lifetime; a value in `NEXT_PUBLIC_*`; tokens or personal data in a log line.
  3. **`web-accessibility-reviewer`** — runs against the built pages: labels, focus order, focus
     return after dialogs, `aria-live` for errors, contrast of the status tokens, keyboard-only
     paths through a form. Catches: icon-only buttons with no name, errors not linked to fields,
     dialogs that lose focus.
- **Decision needed:** which (if any) to create. · **Status:** OPEN.

---

## Backend gaps (carry to the backend chat)

Format: what the screen needs · what the backend offers · what is missing · smallest change ·
impact of waiting.

### Q-B01 — `/me` should say which organization the user belongs to
- **Needs:** the organization to put in every request. **Offers:** `MeView` without it;
  `GET /organizations` filtered to organization-level `ORGANIZATION.READ`. **Missing:** a way for a
  branch/warehouse-only user to find their organization. **Smallest change:** add the account's
  `organizationId` (+ code, name) to `MeView`. **If we wait:** only users with an organization-level
  grant can use the app (enough for the foundations and Products).

### Q-B02 — OpenAPI should mark required and nullable fields (and real status codes)
- **Needs:** types that say `name: string`, not `name?: string`. **Offers:** no `required` arrays on
  response views; request bodies mark only `@NotNull` fields (not `@NotBlank`). **Measured:** 96 response fields are `null` at runtime while typed as non-null; creates
  return 201 but the spec says 200; error responses are not described (G-5, G-14).
  **Smallest change:** springdoc configuration (non-null record components → required, nullable
  ones → `nullable`), `@ApiResponse` for 201/204 and the shared error body. **If we wait:** every screen needs `?? ""`/non-null checks that hide real bugs.

### Q-B03 — Idempotency on master-data writes
- **Needs:** a safe retry of "create product/customer/…". **Offers:** `Idempotency-Key` only on
  document writes; `CLAUDE.md` rule 13 says every state-changing endpoint accepts it (`[plan 03]`).
  **Smallest change:** accept the key on creates. **If we wait:** a retried create returns
  `…CODE_TAKEN` (409); the UI explains "may already exist".

### Q-B04 — Search on product, customer and supplier lists
- **Needs:** pickers ("choose a product") and finding a record by code or name. **Offers:** cursor
  lists without any text filter (customers: `stage` only). **Smallest change:** `?q=` matching code
  prefix / name contains, same cursor envelope. **If we wait:** pickers work only by scrolling —
  unusable past a few hundred rows; W-027 ships without search.

### Q-B05 — Stock on hand for a warehouse
- **Needs:** "what is in this warehouse". **Offers:** `GET /inventory/balances` needs **both**
  `warehouseId` and `productId`. **Smallest change:** make `productId` optional, return a cursor
  page. **If we wait:** W-052 is BLOCKED; stock can be checked one product at a time.

### Q-B06 — Money and quantities as strings in JSON?
- **Offers:** JSON numbers (exact in JS up to ~15–16 significant digits). **Question:** switch to
  strings now, while the web app is the only client? **If we wait:** safe for realistic SME amounts;
  the web never does money arithmetic. A later switch is a breaking API change.

### Q-B07 — Names for referenced ids
- **Needs:** customer name on an order row, product name on a line. **Offers:** only ids
  (`customerId`, `productId`, `uomId`…) and no batch lookup (G-13). **Smallest change (either):**
  add `code` + `name` of referenced master data to document responses, or `GET /products?ids=…`
  (same for customers, suppliers). **If we wait:** document screens need per-row lookups (not
  allowed, rule D11) → sales/purchasing list and detail screens are BLOCKED on this.

### Q-B08 — Core plan 18d/18e timing
- **Needs:** list endpoints for 8 document types (18e) and the new envelope on 5 existing lists
  (18d). **If we wait:** W-050, W-051, W-053, W-060, W-061, W-070, W-075 (journal list part) and
  W-076 stay BLOCKED; everything else proceeds.

### Q-B09 — Refresh grace window
- **Offers:** strict rotation, reuse revokes the family (`docs/core/BACKLOG.md` → identity).
  **Needs:** only if Q-19 says more than one web instance, or mobile users see forced sign-outs.
  **If we wait:** fine for one instance.

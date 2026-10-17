# V1 release plan — everything left in the web, plus what the backend added on 2026-10-17

Status: **APPROVED 2026-10-17 ("go", all seven defaults) — BUILT except what only the owner can do (§12).**
Written 2026-10-17 by the frontend. Combines four sources into one ordered list:

1. **Left over** from the work already planned (G3 follow-ups, H-5, the principal review, the V1 list in `PROGRESS.md`).
2. **New from the backend** (shared board threads B-008 … B-012, backend plans 29–32, one roll-up: B-011).
3. **Not yet planned** but needed to ship (printable documents, accessibility, production readiness).
4. **The owner's own gate**: the 82 tasks in `tasks/master-tracker.md` that sit in REVIEW until the owner checks them by hand.

Where a number is an estimate it is the frontend's working time, based on how long slices 1–2 of H-5 took (1–2 h each, mostly
e2e runs). Calendar time also depends on how fast the owner reviews.

## 1. Where we are

- **Built and verified:** every V1 screen planned so far (catalog, customers, suppliers, purchasing, sales, inventory, accounting, identity, audit log), the whole G3 access model (locations, org units, scoped permissions, stock counts, transfers) and, from H-5, server-searched customer and supplier pickers (commits `5c68bd2`, and the supplier slice inside `dcd66d7`).
- **Gates today:** `pnpm check` ✓ (1 446 unit tests), `pnpm build` ✓, e2e green on the affected specs.
- **Not done:** product pickers (H-5 slice 3–4), the backend's new contract (below), printable documents, account detail, opening stock, accessibility, production readiness, the owner's hand check.
- **Backend state:** V1 backend is complete; plans 26 (stock adjustments post to the ledger), 27 (business-date limits), 28 (stock count) are adopted by the web already. Plans 29–32 landed on 2026-10-17 and are what is new (§2).

## 2. What the backend added (B-011 is the roll-up; B-008 … B-012 have the contract)

| # | Backend change | Thread | What the web must do | Size |
|---|---|---|---|---|
| N1 | **Sync**: `make fresh`, `make demo`, `pnpm gen:api`, `pnpm gen:permissions` (52 permissions: `CUSTOMER.LOCATE` is new). One **breaking rename**: `StockReservationView` → `StockReservationListView` on `GET /inventory/reservations`. | B-011 | Regenerate, fix the compile errors (only the rename is expected), map new error codes (`CUSTOMER.GEO_POINT_INVALID`, `SALES.DELIVERY_DATE_INVALID`, `PRODUCT.CONVERSION_NOT_DEFINED` from the demand read). | 2–3 h |
| N2 | **A person sees the places they act in** (structure lists and by-id reads follow grants of any permission; a structure write by someone who only acts there is now **403**, not 404). Answers F-012. | B-008 | Remove the "location-only person sees nothing" degradation from the structure loaders; keep "chain incomplete → offer, let the server answer" for an organization-wide-only grant; **re-run the persona suite with one persona *without* `LOOKUPS`** to prove it; role-setup text no longer says a location-only person needs a company-wide read to see their own place; re-probe F-012 and resolve it; treat a structure-write 403 as "not allowed" (calm toast), not "not found". | 3–5 h |
| N3 | **Place names on stock lists**: `location {id, code, name}` on stock balances, movements and reservations. | B-008 slice 2 | Read `row.location` instead of resolving names through the picker (simplifies three mappers and their tests). | 2–3 h |
| N4 | **Delivery day on a hand-made order**: optional `scheduledFor` on `POST /sales-orders`; 422 `SALES.DELIVERY_DATE_INVALID`. | B-012 | One optional "Delivery day" date on the sales order form (and standing-order drafts keep theirs); show it on order detail and list; show the server's message at the field; never clamp in the browser. | 3–4 h |
| N5 | **Next-day demand**: `GET /sales/demand` — per place and product: subscription, drafted, committed, needs-stock, available, shortfall, plus totals and `preparable.templateCount`. Read-only, `SALES.READ`. "Prepare all" is the existing `due` + `due/drafts` (≤ 200 ids per call). | B-009 | A new planning screen (§4 W-DEM). | 1–1.5 days |
| N6 | **Customer map pin**: `point` on a customer address; `PUT`/`DELETE …/addresses/{id}/point` with `If-Match`; `CUSTOMER.LOCATE`; `deliveryPoint` on orders, deliveries and the due list (only for callers who also hold `CUSTOMER.READ`). | B-010 | Address form with coordinates, paste-a-link parser, "use my current location", a lazily loaded map picker; "Open in Maps" wherever a customer or delivery is shown (§4 W-MAP). | 2–3 days |

B-011 also asks the web to reply with a start date, any contradiction found after regenerating, and whether `deliveryPoint` being `null` for a `SALES.READ`-only person fits the delivery screens (§7, decision D3).

## 3. Left over from earlier work

| # | Item | Source | Size |
|---|---|---|---|
| L1 | **H-5 slice 3 — product pickers** (order lines, quick sale, direct purchase, transfers, counts, adjustments, price form, template form, movements/reservations filters). A chosen product carries its unit and batch flag. | H5 plan §6 | 2–3 h |
| L2 | **H-5 slice 4 — retire**: delete the whole-table option loaders, a test that fails if a customer/supplier/product picker reads a whole table, docs, close H-5 in the review. | H5 plan §6 | 1 h |
| L3 | **M-5**: `occurredAt` defaults to when the form was *opened*, so a counter screen opened at 09:00 records a 12:30 sale as 09:00. Default it at submit unless the person edited it. A real bug. | principal review M-5 | 1–2 h |
| L4 | **Account detail / balance** page (chart row → balance as of a date, entries). | `PROGRESS.md` V1 list | 3–5 h |
| L5 | **Opening-stock entry** — now possible (plan 26 posts adjustments to the ledger): a guided screen over the adjustment with reason `OPENING_BALANCE`, with the books effect shown. | `PROGRESS.md` V1 list; B-004 | 3–5 h |
| L6 | **Home page** (W-025, IN_PROGRESS): due deliveries today; add a shortcut to the demand screen and a "shortfall tomorrow" hint. | tracker | 2–3 h |
| L7 | **Printable documents** — sales invoice, customer receipt, delivery note (and the purchase order a supplier receives): a print stylesheet or a print route per document, organization name and currency, page breaks, "Print" button; no PDF library. | `PROGRESS.md` V1 list | 1–2 days |
| L8 | **Fat routes and duplicated forms** (M-3 / M-4 / M-7): PO form ↔ direct purchase form 82 % alike, route files that compose screens, `as never` path casts. Quality, not a release blocker; do it **last**, only if time allows, and only behind green tests. | principal review | 1–2 days (optional) |
| L9 | Open backend asks still acknowledged only: F-009 (find a document by number; sales orders by customer), F-010 (units on line views), F-011 (password policy). Web adopts each when the backend ships it; none blocks V1. | board | per thread |

## 4. The two new screens in detail (the owner reviews these designs before code)

### W-DEM — Next-day demand (N5), route `/sales/demand`
- **What it shows:** a date (default tomorrow in the organization's timezone), optional place and org-unit narrowing (the same `PlaceFilters`), and the answer as a table by place then product: wanted from *subscription / drafted / committed*, *needs stock*, *on the shelf*, **shortfall highlighted** (never a colour alone — a word and an icon too), totals per product, `generatedAt` ("as of 14:02"), and a plain sentence that it is advice, not a reservation.
- **Prepare drafts:** "Prepare N drafts" uses the existing `GET /recurring-order-templates/due` + `POST …/due/drafts`, batches of 200 with one `Idempotency-Key` per batch, a confirm dialog that says what will be created and that nothing is reserved until confirmed; after success the demand is re-read (the quantity moves from subscription to drafted, needs-stock unchanged).
- **Rules honoured:** all quantities are base-unit decimal strings (never `Number`); out-of-reach places are simply absent (no "403" wording); `PRODUCT.CONVERSION_NOT_DEFINED` shows the server's message with a link to the product's conversions.
- **Files:** `app/(app)/[org]/sales/demand/page.tsx`, `features/sales/demand/{keys,mappers,schemas,loaders,queries,policies,screen}.ts` + `components/{demand-table,demand-filters,prepare-drafts}.tsx`, menu entry under Sales, hub card.
- **Tests:** mapper (totals, shortfall rule shown as the server gave it), policy (`SALES.READ`), component states (empty, loading, error, partial), prepare-drafts batching (201 ids → two calls), e2e with raw-SQL-free data through the API helpers (templates, orders, stock) asserting a short place, then preparing drafts and seeing the move.

### W-MAP — Customer location (N6)
- **Address form:** latitude/longitude fields; one box that accepts pasted `23.7806, 90.4150`, `@lat,lng` / `?q=lat,lng` map links (a short `maps.app.goo.gl` link cannot be resolved offline — the form says to paste the coordinates); **"Use my current location"** (browser Geolocation: shows the accuracy, asks to confirm, sends `source: DEVICE`; if denied, manual entry still works; **never sends 0,0**); a **lazily loaded map picker** (OpenStreetMap tiles + Leaflet; `source: MAP`) loaded only when opened so it stays inside the JS budget.
- **Set / clear on an existing address:** `PUT`/`DELETE …/point` with `If-Match`; offered when `can(CUSTOMER.LOCATE)` **or** `can(CUSTOMER.MANAGE)`; 403/404/412/428 handled as everywhere; editing the address text never sends a point (the backend rejects it).
- **Open in Maps:** `https://www.google.com/maps/search/?api=1&query=<lat>,<lng>` from `deliveryPoint` on sales order, delivery, the due-delivery list (Home) and the customer detail; hidden when `null`. No API key, nothing sent to Google by our server.
- **Privacy:** coordinates may be a private home — show them only where the address is already shown to the same person; the role editor gets `CUSTOMER.LOCATE` from the regenerated catalog.
- **Needs from the owner:** HTTPS in production (the browser refuses Geolocation otherwise — this ties to §5 P2) and approval to add **one dependency, Leaflet** (decision D2).
- **Files:** `lib/geo/{parse-point,maps-link}.ts` (pure, fully unit-tested), `components/patterns/{point-fields,map-point-picker.client,open-in-maps}.tsx`, `features/customer/customers/{address-form,point-mutations,point-queries}`, edits to the order / delivery / due-list views, tests incl. a mocked `navigator.geolocation` and a JS-budget check (`pnpm budget`).
- **Tests:** parser table (every accepted and refused form, the 0,0 rule, rounding), geolocation granted/denied/timeout, form never submits a point on an address-text edit, `If-Match` flow, e2e: pin an address by pasted coordinates, see "Open in Maps" on the order and not for a cashier-only persona.

## 5. Not planned until now but required before V1

| # | Item | Size |
|---|---|---|
| P1 | **Accessibility pass**: keyboard-only walk of every create flow, focus order and visible focus, labels on every control, live regions for toasts and "searching…", colour contrast, an automated axe check inside the e2e suite on the main screens, fixes. | 1–2 days |
| P2 | **Production readiness**: deployment target decision (D1), Dockerfile for the web, **HTTPS and a reverse proxy** (also required by the map's "current location"), `TRUST_PROXY` set correctly, monitoring and client-error reporting destination, database backups and a tested restore, security headers recheck (CSP with the OSM tile host if the map ships), a load test of the main flows, a deploy-and-rollback rehearsal. | 3–5 days (owner-dependent) |
| P3 | **Go-live import**: customers, suppliers, products, prices and opening stock from the business's own sheets — a documented CSV path through the existing API (or the backend's, if the owner wants one); rehearse on a copy. | 2–3 days |
| P4 | **CI**: the nightly e2e workflow exists but has never run on GitHub; run it once, fix what it finds, keep it green. | 2–4 h |
| P5 | **Bangla** (language and number/date formats) — only if the owner puts it in V1 (decision D4). | several days |
| P6 | **Owner hand check** of the REVIEW tasks and the new screens, with a checklist I produce per phase; tasks become DONE only on the owner's say. | 2–4 days of the owner's time |

## 6. Order of work (each step: plan if bigger than one file → build → `pnpm check`, build, affected e2e → hand-check steps → proposed commit → stop)

| Phase | Steps | Why this order | Exit criterion | Estimate |
|---|---|---|---|---|
| **0 — Sync** | N1 → N3 → N2 | Everything new needs regenerated types; the rename breaks the build until fixed; N2 removes a workaround and proves it with a persona test. | `gen:api`/`gen:permissions` clean; persona suite green with one persona without `LOOKUPS`; F-012 resolved; B-008 answered. | 1 day |
| **1 — Finish H-5** | L1 → L2 | Already in flight; products are the biggest slice. | No page reads a whole customer/supplier/product table; the gate test passes; H-5 closed. | 0.5 day |
| **2 — New backend features** | N4 → N5 (W-DEM) → N6 (W-MAP) | Small first; demand uses delivery days; the map is the largest and needs the HTTPS answer. | Each screen hand-checked; B-009/B-010/B-012 answered with evidence. | 4–5 days |
| **3 — Correctness and gaps** | L3 (M-5) → L5 (opening stock) → L4 (account detail) → L6 (Home) | M-5 is a real bug; opening stock leads the go-live import. | Counter sale dated when pressed; opening stock books to the ledger and shows in the trial balance. | 1.5–2 days |
| **4 — Paper and polish** | L7 (printable documents) → P1 (accessibility) → P4 (CI) | Paper is a business necessity; a11y is cheaper before more screens exist. | Invoice/receipt/delivery note print cleanly; axe clean on the main screens; CI green on GitHub. | 3–4.5 days |
| **5 — Ship** | P3 (import) → P2 (production) → P6 (owner hand check) → P5 (Bangla, if in V1) | Needs the owner's decisions and real data; the hand check is the final gate. | Rehearsed deploy + rollback; backup restored; import rehearsed; tracker DONE. | 1.5–2.5 weeks, owner-dependent |
| **Optional** | L8 (refactors), L9 (threads as the backend ships them) | Quality only; only behind green tests. | — | 1–2 days |

**Total:** frontend build work ≈ **9–12 working days** (phases 0–4) before any owner time; with production readiness, the import and the hand check, V1 is about **3–4 weeks** of calendar time if work is continuous and review is prompt.

## 7. Decisions needed from the owner (each has a default — "go" accepts all)

| # | Question | Default |
|---|---|---|
| D1 | Where will V1 run (own server, a cloud VM, a PaaS)? It fixes the Dockerfile, proxy and backup work in P2. | Own Linux VM with Docker, Caddy/nginx for HTTPS, nightly `pg_dump`. |
| D2 | Add **Leaflet** (and OpenStreetMap tiles) for the map picker? Free, no key, loaded only when opened. | Yes. Without it the form still has coordinates, paste and current location. |
| D3 | `deliveryPoint` is `null` for a `SALES.READ`-only person: a delivery man's role needs `CUSTOMER.READ` too. Fine? | Yes — document it in the role-setup text and the demo roles. |
| D4 | Is **Bangla** part of V1? | No — V1 in English; Bangla is the first post-V1 item. |
| D5 | Demand screen placement and default date. | Sales → "Next-day demand", default tomorrow in the organization's timezone. |
| D6 | The slice-2 supplier commit sits inside the backend's `dcd66d7`. Split the history (a rebase of two unpushed commits) or leave it? | Leave it; from now on I stage by explicit path in one commit call. |
| D7 | Refactors (L8) before or after V1? | After. |

## 8. How the owner verifies each phase by hand (short form; the detailed list lands with each step)

- **Phase 0:** `make fresh && make demo`; sign in as a location-only person (no company-wide read role): their shop appears in pickers, lists and the structure screens; a structure *write* by them says "not allowed", not "not found".
- **Phase 1:** network tab on New order / Quick sale: no whole-table reads; typing finds a product far down a long list.
- **Phase 2:** an order with a "Delivery day"; the demand screen for tomorrow shows it, shortfall flagged; "Prepare N drafts" moves quantities from *subscription* to *drafted*; pin a customer's address three ways; tap "Open in Maps" from an order as a delivery-man persona.
- **Phase 3:** open a counter sale at 09:00, press Save at 12:30 → dated 12:30; enter opening stock → trial balance still zero and inventory = stock value; account page balance as of a date.
- **Phase 4:** print an invoice, receipt and delivery note (browser print preview); tab through a full order without a mouse.
- **Phase 5:** a clean deploy on the target, a restore from backup, an import rehearsal, the REVIEW tasks.

## 9. Risks

- **HTTPS timing:** the map's "current location" cannot be tested on a plain-HTTP deployment. Mitigation: it works on `localhost`; production HTTPS is in P2; the form degrades to manual entry.
- **Backend still moving** (plans 29–32 landed in one day): regenerate and re-run the persona/parity suites at the start of each phase; contract surprises go to a thread, never fake data.
- **JS budget:** the map must be lazy; `pnpm budget` is part of its exit criterion.
- **Estimates are the frontend's only**: production readiness and the owner's hand check are the least predictable.

## 10. Out of scope (deferred by the project, not forgotten)

Production/BOM, VAT, multi-currency, returns, reports and financial statements, offline mode, reverse geocoding (pin → address text), a Google-Maps picker inside the app (needs a billing key), cost-centre reports, budgets.

## 11. Definition of "V1 released" for the web

1. Every screen in §1–§5 built, with `pnpm check`, `pnpm build`, `pnpm budget` and the full `pnpm e2e` green against a backend built from HEAD.
2. The owner has hand-checked and marked the tracker tasks DONE.
3. A rehearsed deploy, rollback, backup restore and data import.
4. Board: no OPEN thread addressed to `frontend`; `PROGRESS.md` and the decision log current.

## 12. Completion record (2026-10-17)

| Plan item | Result |
|---|---|
| N1–N3 sync, B-008, place names | done; persona without structure-read proves B-008; F-012 resolved |
| N4 delivery day (B-012) | done (`e2e/delivery-day.spec.ts`) |
| N5 demand screen (B-009) | done (`plans/W-DEM-next-day-demand.md`) |
| N6 map pin (B-010) | done (`plans/W-MAP-customer-location.md`, ADR-044) |
| L1–L2 product pickers, H-5 | done (ADR-043) |
| L3 M-5 date at Save | done (ADR-045, 18 forms + 2 reverse dialogs, gate test) |
| L4 account detail and balance | done: `/accounting/accounts/[id]` (natural-side balance, as-of day, entries); linked from the chart and the trial balance |
| L5 opening stock | done: `/inventory/opening-stock` (a sheet; one stock-in per row, key derived from one press; half-done sheets resume) |
| L6 home | done: tomorrow's demand card, Open in Maps on scheduled deliveries |
| L7 printable documents | done: Print on the 7 sales/purchasing documents, letterhead, no shell on paper (`e2e/print.spec.ts`) |
| L9 backend threads | F-009, F-011, F-013 resolved; F-010 step 1 adopted (`baseUomCode`) |
| Plan 33 follow-ups | password policy + `IDENTITY.PASSWORD_TOO_WEAK` at the field; "Recorded by" by name where allowed |
| P1 accessibility | axe (WCAG 2.1 A/AA) on 17 screens + a dialog with the map, a keyboard-only order entry, real defects fixed (name must contain the visible label; `<dl>` content); manual screen-reader pass remains the owner's |
| P2 production readiness | `deploy/` kit, Dockerfile, Caddy HTTPS, backup + restore-check (tested), smoke, runbook, monitoring/log guidance, load guidance |
| P3 go-live import | `scripts/import` (tested against a real backend: check, apply, re-apply changes nothing) |
| P4 CI | e2e workflow now also runs on pushes to `main`; `deploy-checks.yml` added (**not yet run on GitHub — it runs on the next push**) |
| P5 Bangla | not in V1 (D4 default); first post-V1 item |
| P6 owner hand check | **the owner's** — the tracker's REVIEW tasks and the new screens |
| L8 refactors (M-3/M-4/M-7) | deliberately left (D7: after V1) |

What is left is not code: choose the machine and domain, run the first deploy and the restore check there, rehearse the import on a restored copy, hand-check, sign off.

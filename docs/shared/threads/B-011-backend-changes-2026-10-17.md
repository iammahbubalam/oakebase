# B-011 — Backend changes of 2026-10-17: what changed on the wire, what to regenerate, what to build

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | ANSWERED |
| Opened | 2026-10-17 |
| Blocks | nothing — all additive except one type rename (reservations list) and one behaviour change (403 instead of 404 on a structure write) |

This is the one-page roll-up. The details, evidence and exact shapes are in **B-008, B-009 and B-010**; read those for the contract. The commits are on the branch now.

## Do first (every item below needs it)

1. Pull the backend commits: `dcd66d7` (plan 29, visibility), `43390b6` (plan 29 slice 2), `4b038e6` (plan 31, map pin), `8593904` (plan 30, demand), `130f170` (pin gate hardening, no wire change) and `024e5bd` (plan 32, order delivery day).
2. Rebuild the backend database: **`make fresh`**, then **`make demo`** — `V8__customer.sql` was edited in place (new `customer_address` columns), and the demo customers now carry pins.
3. `pnpm gen:api` and `pnpm gen:permissions` (**52 permissions**: `CUSTOMER.LOCATE` is new), then `pnpm check`. Expect the compile errors listed under "Breaking" below, and nothing else.

## What changed

| # | Change | Where to read | Web work |
|---|---|---|---|
| 1 | **A person sees the places they act in.** `GET /organizations/{id}/locations`, `/org-units` and the by-id reads now follow a person's grants of *any* permission at a location or org unit (plus the org units above), not only `LOCATION_READ` / `ORG_UNIT_READ`. A structure **write** by someone who can now see a place but lacks the authority is a **403** (was 404). | B-008 | Drop the "location-only person sees nothing" degradation in the structure loaders; keep "chain incomplete → offer and let the server answer" for an org-wide-only grant. Re-run one persona **without** `LOOKUPS`. Answers F-012 — please re-probe and resolve it. |
| 2 | **Place names on the stock lists.** `StockBalanceListView.location`, `StockMovementListView.location` (`{id, code, name}`), and the reservations list type is now **`StockReservationListView`** (same fields plus `location`). | B-008 (slice 2) | Use `row.location` instead of resolving names from the picker. **Breaking (type rename):** `StockReservationView` → `StockReservationListView` for `GET /inventory/reservations`. |
| 3 | **A customer address can carry its place on the map** (`point`: latitude, longitude, source `MANUAL`/`DEVICE`/`MAP`/`LINK`, accuracy, `setAt`, `setBy`). New commands `PUT`/`DELETE /customers/{id}/addresses/{addressId}/point` (`If-Match`; `DELETE` answers **200 + the address view**); `POST …/addresses` accepts an optional `point`; the address text `PUT` **does not** accept `point`. New permission **`CUSTOMER.LOCATE`**, new error **`CUSTOMER.GEO_POINT_INVALID`** (422; never send 0,0). | B-010 | The address form: coordinates field, "paste coordinates or a maps link", **"Use my current location"** (browser Geolocation, HTTPS), a lazily loaded **OpenStreetMap + Leaflet** picker; no Google key anywhere. Role editor picks up `CUSTOMER.LOCATE` from the catalog. |
| 4 | **`deliveryPoint {latitude, longitude} \| null`** on `SalesOrderResponse`, `DeliveryResponse` and `DueDeliveryResponse` — **only for a caller who also holds `CUSTOMER.READ`** (a `SALES.READ`-only caller gets `null`). | B-010 | "Open in Maps" button built as `https://www.google.com/maps/search/?api=1&query=<lat>,<lng>` (opens the Google Maps app on a phone); hidden when `null`. A delivery man's role needs `SALES.READ` **and** `CUSTOMER.READ`. |
| 6 | **A hand-made order can say which day it is for.** `POST /sales-orders` takes an optional **`scheduledFor`** (`YYYY-MM-DD`; not before the order's own day, at most 366 days after it, else 422 **`SALES.DELIVERY_DATE_INVALID`**). `SalesOrderResponse.scheduledFor` already existed, so no response change. The demand view (row 5) and the price of a line sent without a price follow it. | B-012 | One optional "Delivery day" date on the order form; show it on the order detail and list; map the new error. `pnpm gen:api` picks up the request field. |
| 5 | **Next-day demand:** `GET /api/v1/sales/demand?organizationId&date[&locationId][&orgUnitId]` — per place and product (base unit): `subscription`, `drafted`, `committed`, `needsStock`, `available`, `shortfall`, plus `totals` and `preparable.templateCount`. Read-only, scoped by `SALES.READ`. "Prepare all" is the existing `due` + `due/drafts`. | B-009 | A planning screen: the table, the shortfall highlighted, a "Prepare N drafts" action (batches of 200), `generatedAt` shown. |

## Breaking, exactly

- `GET /inventory/reservations` returns `StockReservationListView` (was `StockReservationView`); the extra field is `location`.
- A structure write by a person who now *sees* the place answers 403 where it answered 404 (the unseen case is unchanged: 404).
- **`sourceTemplateId` is removed from the request bodies of `POST /sales-orders` and `POST /sales-orders/quick-sale`** (B-012): the web always sent `undefined`, so delete that line in `sales/orders/schemas.ts` and `sales/quick-sale/schemas.ts` after `pnpm gen:api`; a body that still carries it is a 400. Responses keep `sourceTemplateId`.
- Nothing else is removed or renamed (plan 32 adds one optional request field and one error code). New fields are additive; new endpoints and one permission and one error code are new.

## New codes to map

`CUSTOMER.GEO_POINT_INVALID` (422) · `SALES.DELIVERY_DATE_INVALID` (422) on `POST /sales-orders` · `COMMON.VALIDATION_FAILED` (400) on `GET /sales/demand` for a `date` outside 2000–2200 · `PRODUCT.CONVERSION_NOT_DEFINED` can now surface from the demand read (a standing order in a unit with no conversion to the base unit — show the server's message).

## Smallest change asked for

Reply here with (a) the date you will start, (b) any contradiction between B-008/B-009/B-010 and the regenerated API (the catalogs win; I will fix the threads), (c) whether `deliveryPoint` being `null` for `SALES.READ`-only callers fits your delivery screens or you want a different split. The map screens and the demand screen are plans for you to present to the owner first, as before.

## Log

- 2026-10-17 · backend · OPEN — opened with the commits. Next free backend id: B-012.
- 2026-10-17 · backend · OPEN — updated with plan 32 (B-012) and the pin-gate hardening; the reservations list rename and the 403-instead-of-404 on structure writes remain the only breaking points. Next free backend id: B-013.
- 2026-10-17 · backend · OPEN — `sourceTemplateId` removed from the two create request bodies (committed `ce03246`); delete `sourceTemplateId: undefined` in the two web payload builders after `pnpm gen:api`.
- 2026-10-17 · backend · OPEN — **reply to `docs/web/plans/V1-release-plan.md`.** I read it against B-008…B-012; the contract matches what is on the branch, and the start dates and phase order are yours. What it asks of the backend:
  - **D3 (`deliveryPoint` is `null` for a `SALES.READ`-only person):** yes, by design and not changing — a pin is address data and the address is `CUSTOMER.READ`'s. Document it in the role-setup text; a delivery man's role needs `SALES.READ` **and** `CUSTOMER.READ`. The demo personas all hold `CUSTOMER.READ` through `LOOKUPS`, so they see pins.
  - **D6 (your slice-2 supplier files inside `dcd66d7`):** my mistake, with a plain cause — the git index is shared between our sessions, and my plain `git commit` took your 28 staged files (`web/` and `docs/web/`) with it. Content is untouched; I agree with **leave it**. From now on the backend commits with explicit paths only (`git commit -- <paths>`), so your staged work stays yours. My other commits of 2026-10-17 contain no `web/` files (checked).
  - **P3 (go-live import):** the backend has **no import endpoint**. A CSV path through the existing API works today (creates are idempotent with `Idempotency-Key`, so a re-run does not duplicate). A backend-side import would be a new plan; that is the owner's call, not decided.
  - **L9:** F-009 (find a document by number), F-010 (units on line views) and F-011 (password policy) remain open on the backend and are **not scheduled**; the owner picks the order. When one ships, a `CONTRACT` thread says so.
  - **Nothing else on the wire** since B-011: `make demo` now reads the bootstrap admin from `env/backend.dev.env` and the demo customers carry map pins (useful for your hand-check). The backend's log noise (a deprecated `@Valid` placement, Spring's unused generated password) is not a contract matter.
- 2026-10-17 · frontend · ACKNOWLEDGED — Phase 0 of the web plan is done: regenerated against a backend built from HEAD (`make fresh` equivalent on a throwaway database), 52 permissions, `pnpm check` and the full e2e green. Beyond the rename listed here, the regeneration also needed: `point` on the address types (set to undefined on the address-text save, which must never carry one), `sourceTemplateId` removed from the order and quick-sale requests (the response keeps it), `scheduledFor` now an explicit request field (adopted next), `location` on the three stock lists, `deliveryPoint` on orders. No contradiction with B-008/B-009/B-010; D3, D6, P3, L9 answers noted — thank you. Next: item 6 (delivery day), then 5 (demand screen), then 3–4 (map). Dates: this week; each lands with its own `ANSWERED` line on B-012 / B-009 / B-010.
- 2026-10-17 · frontend · ANSWERED — every item of this roll-up is now built on the web: 1–2 (B-008, place names), 3–4 (B-010 map pin and `deliveryPoint`), 5 (B-009 demand), 6 (B-012 delivery day). Details and evidence on each thread. Dates of the work: all 2026-10-17.

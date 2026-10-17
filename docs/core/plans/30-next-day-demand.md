# Plan 30 — next-day demand: what is wanted tomorrow, by product and place, against what is on the shelf

Status: **approved by the owner 2026-10-17 ("go with 29b then 31 then 30", the plan's defaults) and built 2026-10-17 - see PROGRESS for the build notes.**

> **Refinements made while building (nothing else differs):** (1) `orgUnitId` narrows by the places that unit runs **now** (current structure, `LocationReachQuery`), not by the org-unit stamp on documents, because a standing order has no stamp and "plan this region's day" is about where the region's places are today. (2) A new published query `ProductQuery.baseUomsOf(ids)` (catalog) gives every product's base unit in one statement; nothing else in the catalog changed. (3) `StockAvailabilityQuery.availableAcrossBatches(locationId, productIds)` decides "tracked or not" per balance row (the nil batch is an untracked product's single row) instead of asking the catalog per product, and is held equal to the one-product method by `StockAvailabilityBatchIT`. (4) Shortfall floors a negative shelf at zero: `max(0, needsStock - max(available, 0))`; `available` itself is shown raw. (5) The pure arithmetic lives in `DemandQuantities` (sales/internal/domain). (6) The statement counter used elsewhere sees only Hibernate statements, so the availability query's "one statement" is by construction (one `GROUP BY`) and is not asserted by count. (7) Conversion is per distinct (product, unit, quantity) and skipped when the slot is already in the base unit; a unit with no conversion is a clear `PRODUCT.CONVERSION_NOT_DEFINED`, never a silent gap. (8) **After the audit:** the standing orders are read only for the places the caller may read (`findWithSlotsAt`) and the live drafts are read as template ids only (`liveTemplateIds`), so a shop manager does not pay for every subscriber in the company; `availableAcrossBatches(location, productIds)` takes the batch-tracked flag from the catalog in bulk (`ProductQuery.batchTrackedOf`) exactly as the one-product method does, because a product's flag can change after it was stocked and the leftover rows of the other kind must not be counted; `date` outside the years 2000-2200 is a 400 `COMMON.VALIDATION_FAILED` (the end of the calendar would overflow the day arithmetic). (9) **Names as built:** `DemandServiceTest` became `DemandQuantitiesTest` (the arithmetic is pure), `DemandReachIT` became `DemandApiIT.reach`, and a `DemandQueryCountIT` measures the statement count (3 vs 25 standing orders, each in a different crate quantity). (10) **The audit found the first conversion cache keyed on the quantity**, so 200 subscribers entering varied quantities in a non-base unit cost up to ~400 lookups; `UomConverter.convertAll(productId, quantities, from, to)` now resolves the conversion once per (product, unit) and applies the same rounding as `convert` (they share one private `Resolved` type), and the count test would turn red if it did not. **Known limits, left:** one availability statement per place (a manager over 200 shops issues 200 small indexed queries) and `baseUomsOf` is called twice per request; both are cheap and would change only if measured to matter.
Origin: the owner's question of 2026-10-17 - customers are bulk, retail, daily subscribers and occasional buyers; can the system show tomorrow's total demand and prepare the drafts?
Builds on plan 16 (recurring order templates, `due`, `due/drafts`), plan 11 (reservations), plan 25 (locations, reach).

**Goal:** one read gives the person who plans the day, for any date, **how much of each product is wanted at each place, from which source, how much is on the shelf, and what is short** - and the
existing "prepare drafts" action covers every subscriber who is due.

**In scope:** a read-only demand view (scoped by what the caller may read), one inventory query method, tests, a note for the web (B-009). **Out of scope:** §8.
**Schema:** none (no new table, no migration). **New permission:** none (`SALES.READ`).

## 1. What exists today and the gap

- **Subscribers:** `GET /recurring-order-templates/due?organizationId&date` lists, per customer, the slots due on a date, with the price each would take and the draft already made. It does not add anything up, and its
  quantities are in each slot's own unit.
- **Drafts:** `POST /recurring-order-templates/due/drafts` creates one DRAFT order per chosen template (idempotent per template and date). A draft **reserves nothing and checks no credit** until it is confirmed.
- **Orders already placed:** `GET /sales-orders` filters by place and status only - there is no date filter and no per-product total.
- **Stock:** `GET /inventory/availability` answers per product; `StockAvailabilityQuery.availableAcrossBatches` answers per place and product, one pair at a time.
- Nothing joins the three, so "tomorrow needs 340 L of milk at Gulshan, 220 L is free, short 120 L" cannot be seen.

## 2. The model

**Demand for a date at a place, per product, from three sources - counted once each:**

| Source | What it is | Counted when |
|---|---|---|
| `subscription` | a slot of an ACTIVE template that is due on the date and has **no live order yet** (no non-cancelled order with that `source_template_id` and `scheduled_for = date`) | converted to the product's base unit |
| `drafted` | an order in DRAFT whose delivery day is the date (`scheduled_for = date`, else `occurred_at` falls on the date in the organization's timezone) | `ordered_quantity` (already base unit) |
| `committed` | an order in CONFIRMED / PARTIALLY_DELIVERED for that day | `ordered_quantity − delivered_quantity`, never below 0 |

**Delivery day of an order** = `scheduled_for` when set (every template-prepared draft sets it), otherwise the local date of `occurred_at`. (Open question 1: there is no separate "deliver on" field on a hand-made order.)

**Double counting is the trap, and it is closed by construction:** a subscription slot with a live order is counted as that order (`drafted` or `committed`), never also as `subscription`.

**Shortfall.** Reserved stock is already subtracted from `available` (`on hand − reserved`), and CONFIRMED orders hold reservations, so:

> `needsStock = subscription + drafted` &nbsp;&nbsp;·&nbsp;&nbsp; `shortfall = max(0, needsStock − available)` per place and product,

with `committed` shown for information but **not** subtracted again. Shortfall is per place and never netted across places - a surplus in Dhaka does not cover a shortage in Chattogram; it is a transfer decision (plan 23).

## 3. API surface

`GET /api/v1/sales/demand?organizationId&date[&locationId][&orgUnitId]` - plain `200`, no pagination (bounded: places × products with demand; hundreds, not millions).

```
DemandResponse {
  date, organizationId, generatedAt,
  rows: [ { location:{id,code,name}, product:{id,code,name}, baseUom:{id,code},
            subscription, drafted, committed, needsStock, available, shortfall } ],
  totals: [ { product:{id,code,name}, baseUom, subscription, drafted, committed, needsStock, shortfall } ],   // sum over places
  preparable: { templateCount }       // subscribers due on the date with no live order, within the caller's reach
}
```

- Quantities are decimal strings in the product's **base unit**; no money (pricing stays in `due`).
- **Scope:** only places the caller may read `SALES.READ` at (the same reach as the document lists); `locationId` / `orgUnitId` only narrow; an out-of-reach place is simply absent, never an error (rule 16). Super admin sees all.
- **Drafts:** no new write endpoint. The web calls the existing `due` to get template ids and `due/drafts` to prepare them (200 ids per call; the web batches). The new `preparable.templateCount` tells the screen how many are outstanding.
- **Errors:** none new. `date` is required; a malformed date is the standard 400/422.
- Read-only: no `Idempotency-Key`, no `If-Match`. Safe to call repeatedly.

## 4. Design - three layers

| Layer | Class | Job |
|---|---|---|
| Read model | `sales/internal/service/DemandService` | gathers the three sources and the availability, builds rows and totals; owns no transaction beyond a read-only one |
| Order facts | `SalesOrderRepository.demandFor(organizationId, placeIds, dayStart, dayEnd, date)` (native SQL, `GROUP BY location, product, status class`) | one query for `drafted` + `committed`; no entity loading |
| Subscription facts | existing `RecurringOrderTemplateRepository.findWithSlots` + `template.slotsDueOn(date)` + `orders.findLiveScheduled` | already tested schedule rule - reused, not copied; conversion by `UomConverter.convert` cached per (product, uom) |
| Stock | `StockAvailabilityQuery.availableAcrossBatches(locationId, Collection<productId>)` (**new batch method**, `inventory/api/query`, one SQL per place) | avoids one call per row |
| HTTP | `sales/internal/web/DemandController` | thin; `organizationId`, `date` → service |

`sales → inventory`, `sales → catalog`, `sales → organization` are existing allowed dependencies. The domain rule "what is due" stays in `RecurringOrderTemplate.slotsDueOn`; this plan adds none.

## 5. Failure modes

| Risk | Closed by |
|---|---|
| A subscriber counted twice (template and its draft) | the `subscription` source excludes templates with a live scheduled order; test with and without a draft |
| Wrong unit (litres vs millilitres) inflates the total | conversion through `UomConverter` to base; a test mixes 500 ml and 1 L slots; a missing conversion is a clear `PRODUCT.CONVERSION_NOT_DEFINED`, never a silent skip |
| Timezone: "tomorrow" is the wrong day | the day boundary is the organization's timezone (`organizations.timezoneOf`), tested at a boundary instant |
| Confirmed orders subtracted twice from stock | `committed` is shown, not subtracted; test: confirm an order, `available` falls by it, `shortfall` unchanged |
| N+1 | one order query, one template query, one availability query per place; a query-count test |
| Leaks other places' demand | reach-filtered; matrix test (region manager, shop manager, cashier without `SALES.READ`, other organization) |
| Stale number acted on | `generatedAt` returned; the web shows it; the numbers are advice, the real checks stay at confirm (availability, credit, reservation) |

## 6. Files

New: `sales/internal/service/DemandService.java`, `sales/internal/web/DemandController.java`, `sales/internal/web/view/DemandResponse.java`.
Changed: `sales/internal/persistence/SalesOrderRepository.java` (+ `demandFor`), `inventory/api/query/StockAvailabilityQuery.java` and its implementation in `InventoryService` (+ batch `availableAcrossBatches`), docs (guide §6.2, PROGRESS, `docs/core/api/*` regenerated), thread **B-009** (CONTRACT).
Tests: `DemandServiceTest` (no DB: base-unit conversion, delivery-day rule, no double count), `DemandApiIT` (raw-SQL seeded: templates of every slot kind, drafts, confirmed and part-delivered orders, stock, reservations, two places, two timezones), `StockAvailabilityBatchIT` (raw-SQL, the new api method), `DemandReachIT` (authorization negative).

## 7. Tests (and the ten)

- Subscription only; subscription then prepared (moves to `drafted`, total unchanged); draft confirmed (moves to `committed`, `available` falls, `shortfall` does not double); part-delivered (remaining only); cancelled order ignored; archived/paused template ignored.
- Mixed units; a slot whose unit has no conversion → the clear error.
- Bulk vs retail vs occasional: a daily subscriber, a weekly subscriber, a month-day subscriber, a one-off `DATE` slot, and a hand-made order for tomorrow all appear under the right source.
- Shortfall per place is not netted across places.
- Reach matrix (test 6 family): a shop manager sees only their shop; a regional manager the whole region; a caller without `SALES.READ` an empty result; another organization's data never.
- Date boundary in `Asia/Dhaka` vs UTC.
- Query count constant as rows grow.
- Mutation checks, each red then restored: drop the live-order exclusion (double count); subtract `committed` from available; skip unit conversion; use UTC for the day boundary; ignore the reach filter.
- Touches test 6; reads the ledgers only, so tests 2, 3, 9, 10 are untouched but must stay green.

## 8. Deliberately NOT in this plan

A forecast (no statistics, seasonality or trend - this is a sum of what is known); automatic or nightly draft creation (the "no scheduler" decision of plan 16 stands; ask separately); one combined "demand sheet" document that feeds purchasing or production (the dairy raw-milk case, deferred with production/BOM);
purchase suggestions; route planning; pricing or VAT in the view; a delivery-day field on hand-made orders (open question 1); a stored snapshot of the numbers.

## 9. How the owner verifies by hand

1. Rebuild the dev DB, `make demo`. Create two customers with templates (one `DAILY` 20 L milk, one `WEEKDAY` for tomorrow's weekday 5 L), via `POST /recurring-order-templates`.
2. `GET /sales/demand?organizationId=…&date=<tomorrow>` → milk shows `subscription = 25`, `drafted = 0`, with `available` from stock.
3. `POST /recurring-order-templates/due/drafts` for both → the same call now shows `subscription = 0`, `drafted = 25`, `needsStock` unchanged (no double count).
4. Confirm one draft → it moves to `committed`, `available` drops by it, `shortfall` is unchanged.
5. Create a hand-made order dated tomorrow for an occasional customer → it appears under `drafted`.
6. Sign in as a shop manager → only that shop's rows; as a cashier without `SALES.READ` → empty.

## 10. Verification gates

`./mvnw clean verify -Ddocs.write=true` green; one sonnet `module-auditor` scoped to `DemandService` and the two queries; commit proposed, not made.

## 11. Open questions and decisions (each has a default - "go" accepts all)

1. **Delivery day of a hand-made order.** Today it is `scheduled_for`, else the date of `occurred_at`. A real "deliver on" date on an order would be cleaner (an order taken today for tomorrow). *Default: use the rule above now; raise a separate plan if wrong in practice.*
2. **Shortfall counts only DRAFT + not-yet-prepared subscriptions** (confirmed orders already hold stock). *Default: yes.*
3. **No new write endpoint** - reuse `due/drafts`. *Default: yes.*
4. **Include a per-place breakdown and a per-product total** in one response. *Default: yes.*

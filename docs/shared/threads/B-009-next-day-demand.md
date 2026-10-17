# B-009 — Core plan 30: next-day demand — what is wanted on a day, by place and product, against the shelf

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | ANSWERED |
| Opened | 2026-10-17 |
| Blocks | nothing — one new read endpoint, no new permission or error code |

## What

`GET /api/v1/sales/demand?organizationId&date=YYYY-MM-DD[&locationId][&orgUnitId]` answers, for a day: per **place and product**, how much is wanted from each source, what is on the shelf, and what is short.
It is a read: no `Idempotency-Key`, no `If-Match`, safe to repeat; it writes nothing. It is advice from what is known now (`generatedAt`), not a reservation - the real checks (availability, credit, reservation) stay at order confirmation.

```
{ date, organizationId, generatedAt,
  rows:   [ { location:{id,code,name}, product:{id,code,name}, baseUom:{id,code,name},
              subscription, drafted, committed, needsStock, available, shortfall } ],   // by place, then product code
  totals: [ { product, baseUom, subscription, drafted, committed, needsStock, shortfall } ],  // summed over places
  preparable: { templateCount } }
```

All quantities are decimal strings in the product's **base unit** (never the unit a customer entered).

| Field | Meaning |
|---|---|
| `subscription` | a standing order (recurring order template) **due that day with no draft prepared yet** |
| `drafted` | orders in DRAFT for that day - a prepared standing order is counted here, **once**, never again as a subscription |
| `committed` | confirmed / part-delivered orders for that day: what is **still to go out**; their stock is already reserved |
| `needsStock` | `subscription + drafted` - what still has to come off the shelf |
| `available` | on hand minus reserved at that place now, across the product's active batches (**can be negative**) |
| `shortfall` | `max(0, needsStock - max(available, 0))` per place; the totals' shortfall is the **sum of the places' own** - a surplus at one place never covers a shortage at another (that is a transfer, plan 23) |
| `preparable.templateCount` | standing orders due that day with no draft yet, within what the caller may read |

**A day** is the organization's own timezone (`/me.organization.timezone`). An order belongs to a day by its `scheduledFor` (every prepared draft has one), else by the local date of its `occurredAt` - a hand-made order has no separate "deliver on" date (owner decision pending if one is wanted).
Cancelled, delivered and closed orders do not appear.

## Scope

Only places the caller may read `SALES.READ` at (the same reach as the document lists): a shop manager sees their shop, a regional manager the region, a caller without `SALES.READ` an empty answer. `locationId` and `orgUnitId` (the places that unit runs **now**) only narrow; naming a place outside the reach is an empty answer, never an error (rule 16).

## Preparing the drafts

No new write. Use the existing `GET /recurring-order-templates/due?organizationId&date` for the template ids and `POST /recurring-order-templates/due/drafts` (`Idempotency-Key`, at most 200 ids per call - batch above that). After preparing, call the demand again: the quantity moves from `subscription` to `drafted` and `needsStock` does not change.

## Errors

None of its own. `date` outside the years 2000-2200 is a 400 `COMMON.VALIDATION_FAILED`. A standing order in a unit with no conversion to the product's base unit makes the read fail with `PRODUCT.CONVERSION_NOT_DEFINED` (fix the product's unit conversions) rather than leaving a hole in the totals.

## Evidence

`DemandApiIT` (raw-SQL books: standing orders of every kind, orders in every state, stock, two places, the Dhaka day boundary, the reach matrix and narrowing), `DemandQuantitiesTest`, `StockAvailabilityBatchIT` (the batch availability equals the one-product method for untracked, tracked, over-reserved, blocked and negative cases), `CatalogPublishedApiIT.baseUomsOfProducts`.
Mutation-checked: double counting a prepared standing order, skipping unit conversion, UTC instead of the organization's day, asking committed stock of the shelf twice, no floor on a negative shelf, ignoring the reach for standing orders and for orders, counting delivered quantity as still to go, ignoring the org-unit narrowing.

## Log

- 2026-10-17 · backend · OPEN — posted with plan 30. Next free backend id: B-011.
- 2026-10-17 · backend · OPEN — after the audit: only the standing orders of the places the caller may read are loaded; `date` is bounded to 2000-2200.
- 2026-10-17 · backend · OPEN — committed: `8593904`. Roll-up and the steps to pull and regenerate: B-011.
- 2026-10-17 · frontend · ANSWERED — built after `pnpm gen:api` + `pnpm check`: Sales → Next-day demand (`/sales/demand`, default day = tomorrow in the organization's timezone, place and org-unit narrowing, `generatedAt` shown). Totals by product and per-place tables with the shelf; a shortfall is shown as a symbol and words, per place, never netted; "Prepare N draft orders" uses `due` + `due/drafts` in calls of ≤ 200 with one derived `Idempotency-Key` per call and a confirmation that says a draft reserves nothing. `PRODUCT.CONVERSION_NOT_DEFINED` and the other refusals are shown by the standard error state. Tests: unit, component, e2e on the real backend (short place, Prepare moves subscription → drafted, need unchanged), and a persona check that a one-shop person sees only their shop. Plan: `docs/web/plans/W-DEM-next-day-demand.md`.

# Plan 32 — a hand-made order can say which day it is for

Status: **approved by the owner 2026-10-17 ("go", the plan's defaults) and built 2026-10-17 - see PROGRESS for the build notes.**

> **Refinement made while building (one correction, nothing else differs):** rule 3 (pricing) was written from `pricingMoment`, which only prices a line that was left **unpriced** - and a hand-made line sent without a price is not left unpriced: `doCreate` prices it at creation from the price book at the order's date. So the rule as built is: a line sent without a price takes the price in force **on the delivery day** when one is given (`SalesPriceBook.momentOn`, the same rule a prepared draft uses), else at the order's date; a price that is sent always wins. The behaviour the plan promised is delivered; only the mechanism differed from the paragraph.
>
> **After an automated security review of the commit (a real finding, fixed):** the create-order and quick-sale requests carried a client-supplied `sourceTemplateId` - harmless while a hand-made order never had a `scheduledFor`, but together with it a hand-made order looked like a prepared draft and, through the unique index on (template, delivery day), could occupy **another organization's** standing-order slot (and `prepareDrafts` would then have returned the stranger's order as "already prepared"). A regression test returned 201 for it before the fix. The field is **removed from `CreateSalesOrderRequest`, `QuickSaleRequest` and their commands**: only `SalesOrder.prepare` (preparing a draft from a template the caller may sell from) sets the link; a body that still carries it is a 400 (bodies are strict). Nothing legitimate sent it - the web always sent `undefined`, no test created an order with it.
Origin: plan 30 §11 question 1. The next-day demand view puts an order on a day by its `scheduledFor`, else by the local date of its business date. Only drafts prepared from a standing order have a `scheduledFor`, so a phone order "taken Monday for Tuesday" is either missed on Tuesday (left dated Monday) or has its true date overwritten (dated Tuesday).

**Goal:** a person recording an order by hand can give the day the goods are wanted, beside the day the order was taken, and every part of the system that plans by day (today the demand view) uses it.

**In scope:** an optional delivery day on the create-order call, its validation, the rule that an unpriced line is priced on that day, tests, a note for the web (B-012). **Out of scope:** §8. **Schema: none** (see §2). **New endpoint:** none.

## 1. What exists today (measured)

- `sales.sales_order.scheduled_for date` already exists, nullable, with the comment "the delivery date a draft prepared from `source_template_id` is for (plan 16); null otherwise". It is `updatable = false` on the entity.
- `SalesOrderResponse.scheduledFor` already exists on every order response.
- Who sets it: only `SalesOrder.prepare(...)`, used by `RecurringOrderTemplateService.prepareDrafts`. `SalesOrder.record(...)` (the hand-made path, also behind the quick sale) never sets it, and `CreateSalesOrderRequest` has no field for it.
- Who reads it: `DemandService` (via `SalesOrderRepository.demandFor`: `scheduled_for = :date OR (scheduled_for IS NULL AND occurred_at in the day)`), `SalesOrderService.pricingMoment` (an unpriced line is priced on `scheduledFor`'s day, else on `occurredAt`), and the unique index `sales_order_template_date_unique (source_template_id, scheduled_for) WHERE scheduled_for IS NOT NULL AND status <> 'CANCELLED'` — for a hand-made order `source_template_id` is null and a null never collides in a unique index, so hand-made orders with the same day do not conflict.

## 2. The design in one paragraph

**Reuse `scheduled_for`; add nothing to the database.** "The day this order is for" is the one idea, and a prepared draft was already that — it just had no way to be set by hand. The create-order request gains an optional `scheduledFor` (a date, in the organization's calendar); the order stores it; the response already returns it; the demand view already reads it first. Nothing in the demand query changes. Not touching `V14` also means not even a comment edit: editing an applied migration changes its checksum and would force every local database to be rebuilt again, for a comment. A second column `deliver_on` was considered and rejected: two columns for one idea would leave the demand rule, the pricing rule and the response each choosing between them.

## 3. Rules

1. **Optional.** Omitted → exactly today's behaviour (the order belongs to the day of its business date).
2. **Not before the order's own day, not absurdly far ahead.** `orderDay <= scheduledFor <= orderDay + 366 days`, where `orderDay` is the local date of `occurredAt` in the organization's timezone. Otherwise `422 SALES.DELIVERY_DATE_INVALID`. (A delivery before the order was taken is a typo; more than a year ahead is a typo in the year.) The rule is one small pure class, `DeliveryDates`, so it can be tested without a database.
3. **Pricing.** An unpriced line (allowed on a DRAFT, priced at confirmation) takes the price in force on the delivery day, exactly as a prepared draft already does (`pricingMoment`). A line that was priced when the order was recorded keeps that price. No code change: this is what `pricingMoment` already does for any order with a `scheduledFor`; it is stated here because for hand-made orders it is new behaviour.
4. **Immutable once recorded**, like every other field of the order today (`updatable = false`). A wrong day is corrected by cancelling and recording again; a reschedule command is a follow-up (§8, decision 4).
5. **The quick sale is unchanged** — it records, delivers and invoices in one call, so it is for the day it happens.
6. **Prepared drafts are unchanged** — `prepare(...)` still requires its date and the unique index still applies to them.

## 4. API and errors

- `POST /sales-orders`: new optional body field `scheduledFor` (`YYYY-MM-DD`). Same `Idempotency-Key` behaviour as today: the same key with the same body replays the stored response; the new field is part of the stored request.
- `SalesOrderResponse`: no change (`scheduledFor` is there; for a hand-made order with no date it stays `null`).
- New error `SALES.DELIVERY_DATE_INVALID` (422): "The delivery day cannot be before the day the order is taken and cannot be more than a year after it."

## 5. Files (by path)

New: `sales/internal/domain/DeliveryDates.java`; tests `sales/DeliveryDatesTest.java` (no Spring).
Changed: `sales/internal/web/request/CreateSalesOrderRequest.java` (+ `scheduledFor`), `sales/internal/service/command/CreateSalesOrderCommand.java` (+ field), `sales/internal/domain/SalesOrder.java` (`record(...)` takes an optional `scheduledFor`; `prepare` keeps requiring it), `sales/internal/service/SalesOrderService.java` (`doCreate` derives `orderDay` from the organization's timezone, calls `DeliveryDates`), `sales/internal/service/QuickSaleService.java` (passes `null`), `sales/internal/error/SalesError.java` (+ code), tests `SalesOrderApiIT` and `DemandApiIT` (additions), docs (guide §6.2, PROGRESS, thread B-012, `docs/core/api/error-catalog.md` regenerated).

## 6. Tests (and the ten)

- `DeliveryDatesTest`: same day accepted; next day accepted; exactly +366 days accepted, +367 refused; the day before refused; `null` accepted; the order day is the one in the organization's timezone (an order at 18:30Z is the next day in Dhaka).
- `SalesOrderApiIT` (raw-SQL fixtures): a hand-made order with `scheduledFor` stores and echoes it; omitted stays `null` and behaves as before; before-the-order-day and too-far are 422 with **nothing written**; the same `Idempotency-Key` and body replays the first response (a second order is not created) and a different `scheduledFor` under the same key is `COMMON.IDEMPOTENCY_KEY_CONFLICT`; an unpriced line on an order scheduled for a later day is priced from the customer price in force *that* day at confirmation; two hand-made orders for one customer and day do not collide with the template unique index.
- `DemandApiIT`: an order recorded Monday with `scheduledFor` Tuesday appears in Tuesday's demand and **not** Monday's; one recorded Monday with no date still appears on Monday.
- Mutation checks (each must turn a test red): drop the lower bound; drop the upper bound; ignore the field in `record(...)`; compute `orderDay` in UTC instead of the organization's timezone.
- Touches test 5 (idempotency) on the create endpoint; none of the others.

## 7. How the owner verifies by hand

1. `make fresh`, `make demo`.
2. `POST /api/v1/sales-orders` with `occurredAt` = today, `scheduledFor` = tomorrow, a few litres of milk → 201, the response has `scheduledFor`.
3. `GET /api/v1/sales/demand?organizationId=…&date=<tomorrow>` → the order is under `drafted`; the same call for today → it is not.
4. Repeat with `scheduledFor` = yesterday → 422 `SALES.DELIVERY_DATE_INVALID`; with a date two years ahead → the same.
5. Create one without `scheduledFor` → it still appears on today's demand.

## 8. Deliberately NOT in this plan

A command to **reschedule** an existing order (decision 4); a `?scheduledFor=` filter on `GET /sales-orders` (the demand view is the planning read; a list filter is a separate small addition if a screen wants it); changing what a delivery, invoice or journal entry is dated (they keep their own `occurredAt`, a ledger fact, rule 9); a delivery-time-of-day or delivery window; applying the delivery day to the quick sale.

## 9. Decisions for the owner (each has a default — "go" accepts all)

1. **Reuse `scheduled_for`**, no new column, no migration edit. *Default: yes.*
2. **Unpriced lines are priced on the delivery day** (as prepared drafts already are). *Default: yes.* (Alternative: price on the day the order was taken — then `pricingMoment` must ignore `scheduledFor` for hand-made orders, which splits one rule in two.)
3. **Window: not before the order day, at most 366 days after it.** *Default: yes.*
4. **Rescheduling later, not now** — a wrong day is cancelled and re-recorded for the time being. *Default: later.* (Say if you want the reschedule command in this slice; it is one more command with `If-Match`/idempotency and its own tests.)

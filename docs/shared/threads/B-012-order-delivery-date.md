# B-012 — Core plan 32: a hand-made order can say which day it is for

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | ANSWERED |
| Opened | 2026-10-17 |
| Blocks | nothing — one optional request field, one error code; no response change |

## What

`POST /api/v1/sales-orders` accepts an optional **`scheduledFor`** (`YYYY-MM-DD`): the day the goods are wanted, beside `occurredAt`, the day the order was taken. Before this, only drafts prepared from a standing order carried a day, so a phone order "taken Monday for Tuesday" was either missed in Tuesday's planning or had its true date overwritten.

`SalesOrderResponse.scheduledFor` **already exists** (it was the delivery day of a prepared draft); nothing changes in the responses — a hand-made order with a day now returns it, one without still returns `null`. The next-day demand view (B-009) already reads it first, so an order for tomorrow appears in tomorrow's demand and not today's.

## Rules

- Optional. Left out: the order belongs to its own day, exactly as before.
- **Not before the order's own day, and not more than 366 days after it**, judged in the organization's timezone (`/me.organization.timezone`): an order recorded at 18:30 UTC is already the next day in Dhaka. Otherwise **422 `SALES.DELIVERY_DATE_INVALID`**; nothing is written and the same `Idempotency-Key` may be reused for the corrected retry.
- A line sent **without a price** takes the price in force on the delivery day (customer price, else catalog) — a price that is sent always wins.
- Immutable once recorded, like the other fields of the order: a wrong day is corrected by cancelling and recording again (a reschedule command is a possible follow-up; ask if you want it).
- `POST /sales-orders/quick-sale` is unchanged (it records, delivers and invoices in one call).

## What to do

- The order form gets one optional date, **"Delivery day"**, defaulting to empty (= the order's own day). Offer it beside the order date, not instead of it.
- Show `scheduledFor` as "Delivery day" on the order detail and list when it is set (for a prepared draft it already is the same thing). Do not clamp or "fix" the date in the browser; show the server's message at the field for `SALES.DELIVERY_DATE_INVALID`.
- `pnpm gen:api` (the request schema gains the field) and map the new error code.

## One removal you must make (security hardening, same slice)

`sourceTemplateId` is **removed from the request bodies of `POST /sales-orders` and `POST /sales-orders/quick-sale`**. It let a client link a hand-made order to a standing order, and combined with `scheduledFor` that could occupy another standing order's slot for a day. Only preparing a draft (`POST /recurring-order-templates/due/drafts`) sets the link now; the **responses still carry `sourceTemplateId`** (read-only, unchanged).
A body that still contains the property is a **400** (request bodies are strict). In the web: after `pnpm gen:api`, delete the line `sourceTemplateId: undefined` from `web/src/features/sales/orders/schemas.ts` and `web/src/features/sales/quick-sale/schemas.ts` (the typed payload no longer has the key); nothing else changes.

## Evidence

`DeliveryDatesTest` (5, the rule), `SalesOrderApiIT` (stored and echoed; omitted unchanged; before / too-far / edges; the organization's timezone; idempotent replay and conflict; two hand-made orders for one day; the price on the delivery day; the order for tomorrow in tomorrow's demand only). Mutation-checked: no lower bound, no upper bound, the field ignored when recording, the day taken in UTC, pricing ignoring the delivery day.

## Log

- 2026-10-17 · backend · OPEN — posted with plan 32. Next free backend id: B-013.
- 2026-10-17 · backend · OPEN — committed: `024e5bd`. Roll-up: B-011.
- 2026-10-17 · backend · OPEN — security hardening after an automated review: `sourceTemplateId` removed from the two create request bodies (see above). Committed: `ce03246`.
- 2026-10-17 · frontend · ANSWERED — built after `pnpm gen:api` + `pnpm check`: the sales order form has an optional "Delivery day" date (empty = the order's own day; sent exactly as typed, never clamped), the order detail says "Delivery day" and the list has the column; `SALES.DELIVERY_DATE_INVALID` lands on the day field with the catalog's words (the lines stay). Unit tests (request, refusal, form) and `e2e/delivery-day.spec.ts` (an order for a later day shows it; 2020-01-01 is refused at the field, nothing saved).

# Plan 16 — customer prices, customer lookup at the counter, and flexible delivery schedules

Status: **implemented 2026-09-24** (approved by the human the same day). What changed while building it is in `PROGRESS.md`'s plan 16 entry.

## Goal

What the business asked for on 2026-09-24, in its own words:

- "Each bulk customer has a fixed milk price (80, 82, 85…) — fill it in automatically, but I must be
  able to edit it on the order." Customers are grouped **bulk / retail / khuchra**. A new price
  applies **from now on** only; past orders and invoices never change.
- At the quick-sale counter: type a phone number — if the customer exists, fill them in; if not,
  create them right there. Or just use the Walk-in customer.
- Delivery schedules differ per customer: daily, once or twice a week, specific weekdays, specific
  dates. **The system never creates orders by itself** — it shows what is due today (and can prepare
  draft orders); staff decide whether the milk actually goes.

## In scope

1. **Price book** in `sales`: a price per (customer, product, unit), with history; fallback to
   `catalog`'s flat price. **No per-category prices** (human, 2026-09-24).
2. **Price suggestion** used when an order/quick-sale line comes without a price; a price sent by
   the caller always wins (editable).
3. **Customer category** `BULK` / `RETAIL` / `KHUCHRA` on `customer.customer` — a **label only**
   (for lists and reports); it never decides a price.
4. **Phone lookup + create-at-sale**: `customer.phone` (unique per organization), lookup endpoint,
   and quick sale accepting a new customer's name + phone instead of an id.
5. **One delivery template per customer**, holding any number of *slots*: each slot is a product,
   unit and quantity plus *when* — every day, a weekday, a day of the month, or a specific date —
   so "Monday 5 L, Thursday 3 L" is one template. Optional every-N-weeks, start and end dates.
6. **"Due today" list** and a **"prepare drafts"** command that turns chosen customers' due slots
   into one DRAFT order per customer per date (never confirmed, never delivered automatically).
7. **Drafts carry no price.** A draft line's price is empty until confirmation; on confirm, an empty
   price is filled from the customer's price **effective on the delivery date**. Staff can set or
   change a draft line's price before confirming.

## Out of scope

Quantity-based price breaks ("above 50 L costs less"), promotions/discounts, automatic order
creation or any scheduler, SMS/notifications, per-date quantity changes inside one template (use two
templates), routes/drivers. Returns and credit notes (still deferred).

## Schema (edited into V8/V14 in place — pre-launch convention)

```sql
-- customer (V8)
ALTER customer.customer:                              -- written into CREATE TABLE, not ALTER
    phone          varchar(20),                       -- normalized: digits and leading '+'
    price_category varchar(20),                       -- BULK | RETAIL | KHUCHRA, nullable
    CONSTRAINT customer_price_category_valid CHECK (price_category IS NULL
        OR price_category IN ('BULK', 'RETAIL', 'KHUCHRA'))
CREATE UNIQUE INDEX customer_organization_phone_unique ON customer.customer (organization_id, phone)
    WHERE phone IS NOT NULL AND status <> 'ARCHIVED';   -- an archived customer releases the number

-- sales price book (V14). Insert-only history: a price change is a new row with a later
-- effective_from; nothing is ever updated, so past documents can never be re-priced.
CREATE TABLE sales.customer_price (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid NOT NULL, customer_id uuid NOT NULL,
    product_id uuid NOT NULL, uom_id uuid NOT NULL,
    unit_price numeric(19, 4) NOT NULL CHECK (unit_price >= 0),
    effective_from timestamptz NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(), created_by uuid,
    CONSTRAINT customer_price_unique UNIQUE (customer_id, product_id, uom_id, effective_from));
-- forbid_mutation trigger (append-only; a mistake is corrected by a newer row)

-- recurring_order_template: now one per customer, header only. product_id/uom_id/quantity/
-- unit_price/frequency/day_of_week move to slots.
    every_n_weeks  smallint NOT NULL DEFAULT 1,   -- 2 = fortnightly, counted from starts_on
    starts_on      date NOT NULL,
    ends_on        date,
CREATE UNIQUE INDEX recurring_order_template_one_per_customer
    ON sales.recurring_order_template (organization_id, customer_id) WHERE status <> 'ARCHIVED';
CREATE TABLE sales.recurring_order_template_slot (   -- values of the template, not entities
    template_id uuid NOT NULL REFERENCES sales.recurring_order_template (id),
    position    integer NOT NULL,                     -- PRIMARY KEY (template_id, position)
    kind        varchar(20) NOT NULL,   -- DAILY | WEEKDAY | MONTH_DAY | DATE
    weekday     smallint,               -- WEEKDAY: 1 = Monday .. 7 = Sunday
    month_day   smallint,               -- MONTH_DAY: 1..31 ("31" in a short month = its last day)
    on_date     date,                   -- DATE
    product_id  uuid NOT NULL, uom_id uuid NOT NULL,
    quantity    numeric(19, 6) NOT NULL CHECK (quantity > 0)
    -- CHECK: exactly the field its kind needs is set
);

-- sales_order: which date a prepared draft is for — at most one draft per template per date
    scheduled_for date,
CREATE UNIQUE INDEX sales_order_template_date_unique
    ON sales.sales_order (source_template_id, scheduled_for)
    WHERE scheduled_for IS NOT NULL AND status <> 'CANCELLED';
-- sales_order_line: unit_price / entered_unit_price become NULLABLE, allowed empty only while the
-- order is DRAFT; confirm refuses to leave any line unpriced.
```

## Aggregates and rules

- **Price suggestion** (`PriceSuggestion`, sales/internal/domain, stateless rule): for (customer,
  product, unit, at time *t*) → newest customer price with `effective_from <= t`; else
  `catalog.PriceQuery` (converted to the unit); else none. Returns the price **and its source**
  (`CUSTOMER` / `CATALOG`) so the screen can show why.
- An order or quick-sale line **without** `unitPrice` takes the suggestion; none found →
  `SALES.PRICE_REQUIRED` (400). A line **with** `unitPrice` is used as sent (editable). The price
  actually used is stored on the line, as today — a later price change never touches it.
- **`RecurringOrderTemplate.slotsDueOn(date)`** — the one schedule rule: the slots whose kind
  matches the date (DAILY always; WEEKDAY by ISO weekday; MONTH_DAY by day, "31" = last day of a
  short month; DATE exactly), only when the template is ACTIVE, the date is within
  `starts_on..ends_on`, and `(weeks since starts_on) % every_n_weeks == 0`.
- **Prepare drafts**: per chosen customer, one DRAFT `SalesOrder` with one line per due slot, **no
  prices**, `scheduled_for = date`, `occurred_at` = that date. A second prepare for the same
  template and date returns the existing draft (unique index), so pressing twice is harmless.
- **Confirm** fills every unpriced line from the customer's price effective at the order's
  `occurred_at` (the delivery date), then runs the credit check on the priced total. A line with no
  price and no suggestion → `SALES.PRICE_REQUIRED`, nothing confirmed. Staff can set a DRAFT line's
  price first (`PUT /sales-orders/{id}/lines/{lineId}/price`), which is then used as-is.

## API

| Endpoint | Permission | Notes |
|---|---|---|
| `POST /api/v1/customer-prices` · `GET ?customerId=` | `SALES.MANAGE_PRICES` (new) @ org | set a customer's price from a date; list history |
| `GET /api/v1/sales-prices/suggest?organizationId&customerId&productId&uomId` | `SALES.READ` @ org | the auto-fill value + its source; 400 `SALES.PRICE_REQUIRED` when there is none |
| `GET /api/v1/customers/lookup?organizationId&phone=` | `CUSTOMER.READ` @ org | 200 with the live customer, or 404 — also for an organization the caller cannot read |
| `POST /api/v1/sales-orders/quick-sale` | unchanged | `customerId` **or** `newCustomer: {name, phone, priceCategory?}` |
| `POST/PUT /api/v1/recurring-order-templates` | unchanged | one per customer; slots |
| `PUT /api/v1/sales-orders/{id}/lines/{lineId}/price` | `SALES.SELL` @ warehouse | DRAFT only |
| `GET /api/v1/recurring-order-templates/due?organizationId&date=` | `SALES.READ` @ org | what is due, with suggested prices |
| `POST /api/v1/recurring-order-templates/due/drafts` `{date, templateIds[]}` | `SALES.SELL` @ each warehouse | returns the DRAFT orders |

Creating a customer at the counter goes through a **new published `customer.api.command.CustomerRegistration`**
(sales may import `customer.api`; it may not touch `customer.internal`). It also requires
`CUSTOMER.MANAGE` — a counter account without it can only pick existing customers or Walk-in.

New error codes: `SALES.PRICE_REQUIRED`, `SALES.TEMPLATE_SCHEDULE_INVALID`,
`CUSTOMER.PHONE_TAKEN`, `CUSTOMER.PHONE_INVALID`. Added while building: `SALES.RECURRING_ORDER_TEMPLATE_EXISTS`,
`SALES.RECURRING_ORDER_TEMPLATE_NOT_DUE`, `SALES.UOM_INACTIVE`, `SALES.QUICK_SALE_CUSTOMER_REQUIRED`,
`SALES.CUSTOMER_PRICE_EXISTS`.

## Files (by module)

- `customer`: V8 edit; `Customer` (phone, priceCategory); `api/type/PriceCategory`;
  `api/command/CustomerRegistration` + impl; `CustomerQuery.findByPhone`; lookup endpoint; errors.
- `sales`: V14 edit; `domain/CustomerPrice`, `PriceSuggestion`;
  `RecurringOrderTemplate` + `DeliverySlot` (value) + `slotsDueOn`; `SalesOrderLine` optional
  price while DRAFT; repositories; `CustomerPriceService`,
  `RecurringOrderTemplateService` (due list, prepare drafts), `SalesOrderService`/`QuickSaleService`
  (suggestion, new customer); controllers + request/view records; `SalesPermission.MANAGE_PRICES`.
- Docs: PROGRESS, generated catalogs.

## Tests (and the nine)

- Unit: `slotsDueOn` for every slot kind incl. fortnightly and "31st in February"; price suggestion
  precedence and "newest effective_from not in the future wins".
- Raw-SQL-seeded tests for `CustomerRegistration`, `CustomerQuery.findByPhone` (CLAUDE.md rule).
- IT: auto-filled price on order and quick sale; sent price overrides it; a price change today
  leaves yesterday's invoice untouched; phone lookup hit/miss; quick sale with a new customer
  creates exactly one customer (and a replay creates none — **Test 5**); duplicate phone → 409;
  due list for a mixed set of templates; prepare drafts twice → one draft each (**Test 5** shape);
  cross-organization price, template and lookup → 404 (**Test 6**); price tables reject UPDATE/DELETE
  (**Test 7**).

## How the human verifies it by hand

```bash
# 1. Customer A's milk price is 85 from today
curl -X POST .../customer-prices -d '{"customerId":"'$A'","productId":"'$MILK'","uomId":"'$L'",
  "unitPrice":85,"effectiveFrom":"<now>"}'
# 2. Quick sale for A without a price -> line.unitPrice 85; with "unitPrice":83 -> 83
# 3. Change A's price to 88 from now; re-read yesterday's invoice -> still 85
# 4. GET .../customers/lookup?phone=01711000000 -> 404; quick sale with
#    "newCustomer":{"name":"Rahim","phone":"01711000000"} -> 201; lookup again -> Rahim
# 5. A's template: slots {WEEKDAY 1, milk, 5 L} and {WEEKDAY 4, milk, 3 L}.
#    GET .../recurring-order-templates/due?date=<monday> -> A, 5 L; <thursday> -> A, 3 L; <tuesday> -> none
# 6. POST .../due/drafts {date:<monday>, [A's template]} twice -> the same one DRAFT order, no price
# 7. Set A's price to 88 effective Monday 00:00 (after the draft was made on Sunday), then confirm
#    Monday's draft -> the line is priced 88
```

## Decisions (human, 2026-09-24)

1. No per-category prices; the category is a label. Price = customer's own, else catalog, else typed.
2. One phone number belongs to one customer.
3. One template per customer, with per-day quantities as slots.
4. Drafts carry no price; confirmation prices them at the delivery date's customer price.
5. An archived customer releases their phone number (mobile numbers get reused).

## Open questions

- None.

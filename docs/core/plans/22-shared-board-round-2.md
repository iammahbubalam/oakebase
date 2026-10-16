# Plan 22 — shared board, round 2: F-009, F-010, F-011 (and the way into O-001)

Status: **proposed 2026-10-12 — waiting for approval.** Source: `docs/shared/BOARD.md` threads F-009,
F-010, F-011 (from the web app's principal review) and O-001 (the owner's branch/warehouse question,
which gets its own plan once the owner picks an option). Each thread was checked against the code
first. Decisions follow how the business works and how mature systems solve the same thing.

## Goal

The web app can find a document by its number, label every quantity in the right unit, and rely on
the backend for the password rule. No business rule changes except the password minimum (F-011,
called out below).

## Slices, in order

| Slice | Thread | Size | Schema | Contract change |
|---|---|---|---|---|
| 22a | F-011 password rule | ~4 files | none | stable error code; 8-character minimum |
| 22b | F-009 find by number, orders by customer | ~14 files | `V17` trigram indexes | optional `q` on 9 lists; `customerId` on sales orders (+ `supplierId` on purchase orders) |
| 22c | F-010 base unit on every quantity | ~14 files | none | + `baseUomId`/`baseUomCode` on line, balance and movement views |
| 22d | F-010 entered values on purchasing lines | ~8 files | `V18` + backfill | + `enteredQuantity`/`enteredUnitCost` on purchase-order and direct-purchase lines |

**Migrations:** pre-launch convention — edit in place. The trigram indexes (22b) go into the module files that own the nine tables (`V13`, `V14`), and the entered quantity/cost columns (22d) into `V13`; `V17` is now plan 23's `stock_transfer`, so there are no new files for this plan.

Out of scope: anything in `web/`; the branch/warehouse model (O-001); fuzzy search; searching on
anything but document numbers; changing existing passwords.

## 22a — F-011: password rule

**Verified — the thread is half stale.** The backend does enforce a rule: `BCryptPasswordHasher`
refuses under 5 characters and over 72 bytes, on every path that sets a password (create user,
change password), as `COMMON.VALIDATION_FAILED` with `field=password`. What is genuinely missing is
a stable code the field can show, a deny-list, and a sensible minimum.

**Decisions (NIST SP 800-63B; no composition rules, no forced rotation — those make people write
passwords on walls):**
- Minimum **8** characters (was 5). *This reverses a recorded decision:* the class comment chose 5
  because staff type on warehouse phones and lockout carries the weight. Lockout still does, but 8
  is the floor NIST sets for user-chosen secrets and 5 digits of a phone number is guessable; the
  longer minimum applies to *new* passwords only — nobody is locked out.
- Refused outright: the commonest passwords (a short bundled deny-list, ~100 entries, lower-cased
  compare), a password equal to or containing the username, and one made of a single repeated
  character.
- A new code **`IDENTITY.PASSWORD_REJECTED`** (400) with `details.reason` in `TOO_SHORT`, `TOO_LONG`,
  `COMMON`, `CONTAINS_USERNAME`, `REPEATED`; the message tells the person what to change. Login is
  unchanged (it must never say "too short").
- The check moves from the hasher into `PasswordPolicy` (identity), called by `UserService` before
  hashing, because only it knows the username. The hasher keeps its 72-byte guard (a BCrypt fact).

**Files:** `identity/internal/service/PasswordPolicy.java` (new), `UserService`, `BCryptPasswordHasher`,
`IdentityError` (+ regenerate the error catalog), `AuthenticationIT`/`IdentityApiIT` and the test
helpers that use short passwords (a handful: they move to 8+).

**Tests:** table-driven unit test of every reason; `IdentityApiIT` create + change-password return
the code and `reason`; an existing 5-character account can still log in; boundary 7 refused / 8 ok.

## 22b — F-009: find documents by number

**Verified:** none of the nine document lists has `q`; `GET /sales-orders` has no `customerId`
although deliveries and invoices do.

**Decisions:**
- `q` on `sales-orders`, `deliveries`, `sales-invoices`, `customer-receipts`, `purchase-orders`,
  `goods-receipts`, `supplier-invoices`, `supplier-payments`, `direct-purchases`.
- **Case-insensitive substring of the document number**, not prefix: numbers are `SO-000421`, and the
  person on the phone says "four twenty-one". Same normalisation as every other search
  (`SearchText`: trimmed, lower-cased, `%`/`_` literal, 100-character cap).
- A supplier invoice also matches the **supplier's own invoice number** (`supplier_invoice_no`) — that
  is the number the accountant has in hand. A direct purchase matches its `reference_no`.
- `customerId` on `GET /sales-orders`, and `supplierId` on `GET /purchase-orders` (the same gap,
  mirrored; one line each in the filters).
- Implementation: one more `DocumentKeyset.Condition` per list (`lower(<number column>) LIKE ?
  ESCAPE '\'`), so paging is unchanged. **`V17__document_number_search.sql`**: a `pg_trgm` GIN index on
  `lower(<number>)` for each of the nine tables, measured with `EXPLAIN` as in 19c; without it a
  substring search is a scan of the organization's documents.
- Scope rules are untouched (an out-of-scope caller still gets the empty page).

**Tests:** per list — finds by a middle fragment, case-insensitive, `%` literal, blank = no filter,
over-long = 400, combines with the list's other filters and pages; supplier-invoice match on the
supplier's number; `customerId`/`supplierId` filters; `OpenApiContractIT` that all nine take `q`.

## 22c — F-010 (part 1): the unit of every quantity

**Verified:** line quantities are stored in the product's **base** unit, `uomCode` is the unit the line
was *entered* in, and only sales-order lines carry the entered quantity and price. A web screen that
prints `quantity` next to `uomCode` mislabels it (an order of 2 cartons read "24 CTN").

**Decision:** say it on the wire instead of making clients guess. Every line view that has a
`quantity` gains `baseUomId` and `baseUomCode` (one batch name lookup per page — `UomQuery.summariesOf`
already exists); `StockBalanceListView` and the stock-movement views gain the same two fields. The
existing `uomId`/`uomCode` keep their meaning ("entered in") and their javadoc is corrected to say so.
No schema change: the base unit is the product's.

**Files:** the line responses of purchase order, goods receipt, supplier invoice, delivery, sales
invoice, direct purchase, quick sale; `StockBalanceListView`, `StockMovementListView`; their
services' page mappers. **Tests:** each list has the fields; a carton-entered document shows the base
unit; `OpenApiTruthIT`; statement-count tests prove no per-row lookups.

## 22d — F-010 (part 2): entered quantity and cost on purchasing lines

**Verified:** `purchase_order_line` and `direct_purchase_line` store only the converted base quantity
and cost. Showing "2 cartons @ 480" later means converting back with *today's* conversion factor,
which is wrong if the factor was edited after the order.

**Decision:** store what was entered, exactly as sales order lines already do.
**`V18__purchasing_entered_values.sql`** adds `entered_quantity`/`entered_unit_cost` to the two line
tables (NOT NULL after backfill). **Backfill:** where `uom_id` equals the product's base unit the
entered values equal the stored ones; otherwise the current conversion factor is applied *once*,
inside the migration, and the migration's header says these rows carry a best-effort value (the only
honest option for history that never recorded it). New documents record the true entered values.
Responses gain `enteredQuantity` and `enteredUnitCost`.

**Tests:** raw-SQL-seeded rows migrated in a Flyway test; create with a carton unit stores both;
changing the conversion factor later does not alter the displayed entered values.

## API surface and error codes

New: `q` on nine lists; `customerId` on sales orders; `supplierId` on purchase orders; fields listed
above. New error code `IDENTITY.PASSWORD_REJECTED`. A `CONTRACT` thread (`B-002`) tells the web app
after each slice.

## How the human verifies it by hand

```bash
# 22a
curl -s -X POST "$B/users?organizationId=$O" -H "Authorization: Bearer $T" -H 'Content-Type: application/json' \
  -d '{"username":"zed","password":"zed12345","displayName":"Zed"}' | jq '{code, details}'   # PASSWORD_REJECTED / CONTAINS_USERNAME
# 22b
curl -s -H "Authorization: Bearer $T" "$B/sales-invoices?organizationId=$O&q=0004" | jq '[.items[].invoiceNo]'
psql -c "EXPLAIN SELECT id FROM sales.sales_invoice WHERE organization_id='$O' AND lower(invoice_no) LIKE '%0004%'"   # Bitmap index scan on the trigram index
# 22c / 22d
curl -s -H "Authorization: Bearer $T" "$B/purchase-orders/$PO" | jq '.lines[] | {quantity, baseUomCode, enteredQuantity, uomCode}'
```

## Tests and the nine

Touches test 5 (no new writes — idempotency unchanged) and test 6 (every new filter is re-checked
against the scope rule). None of the nine is weakened. Mutation-checked per slice as before.

## O-001 — the branch/warehouse question (not part of this plan)

The owner decides; this plan only fixes the order: 22a–22d first (independent of it, ~2 days), then
plan 23 for the owner's option. Recommendation and outline are in the reply that accompanies this
plan and, once the owner agrees, in `docs/core/plans/23-stock-points.md`.

## Open questions

None for the owner in 22a–22d. One flagged reversal: the password minimum 5 → 8 (22a).

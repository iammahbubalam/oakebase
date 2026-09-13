# Plan 09 — inventory (stock ledger core)

Status: implemented · 2026-09-10 · `V9__inventory.sql` + `inventory/**`, full `mvn clean verify` green (719 tests). See docs/core/PROGRESS.md decision log for the two implementation-time deviations.

## Why, and what's already decided

Phase 3, the phase `docs/core/PROGRESS.md` itself flags — *"the phase that matters... do not rush
this one."* This is the first of two Phase 3 plans (`inventory`, then `accounting`), and the first
module in the codebase that owns a real ledger: everything rules 1–3 and tests 2/4/7 exist for
starts here.

**Confirmed by the architecture, not asked about** — spec §8 already settles the whole shape:
stock ledger as sole source of truth, `stock_balance` as a derived row, moving-average valuation,
batch/expiry in the grain from day one, negative stock denied by default. Nothing here reopens
those; this plan is the DDL and invariants that shape gives.

**One real scoping decision, made here and flagged rather than silently assumed: `stock_reservation`
is deferred to a later plan, not built in this slice.** Spec §4.4 lists it as inventory's own
aggregate, and the module map is right that inventory owns it — but its only real caller is
`sales`'s order-confirmation flow (spec §10.2), which does not exist until Phase 5. Building it now
means designing its consumption contract against a caller that cannot yet confirm the contract is
right, and a slice this module already carries — movements, balances, batches, adjustments,
transfers, valuation, the negative-stock guard, and tests 2 and 4 — is already the largest single
slice this codebase has shipped. Splitting is the same discipline `supplier`/`customer` already
used (supplier before customer, because purchasing needs it first) applied to time rather than
module: reservations arrive in their own plan, closer to when `sales` is actually being designed,
so the contract is built against a real caller instead of a guess. Tests 2 and 4 do not need
reservations to exist — a concurrent-adjustment race on `stock_balance` proves the identical
`@Version`/`SELECT FOR UPDATE` mechanism spec §14.2 names for "two deliveries, one unit."

**`inventory` does not call `accounting`.** The module map draws no edge between them, and spec
§10's sequence diagrams confirm it: `purchasing`/`sales` call `inventory` *and* `accounting`
separately and do the Dr/Cr posting themselves — `inventory` only computes and stores the
`unit_cost`/`total_cost` a movement carries, for whichever module calls it to read back and post.

**Movement types are RECEIPT, ISSUE, ADJUSTMENT_IN, ADJUSTMENT_OUT, TRANSFER_IN, TRANSFER_OUT — a
fixed V1 list, not the fully open list spec §8.1 describes in the abstract.** Spec's point is that
*returns, wastage, spoilage, shrinkage and production output are data, not new schema* — true, and
still true here: every one of those is an `ADJUSTMENT_IN`/`ADJUSTMENT_OUT` with a reason, not a new
column or table. The six-value `CHECK` is the V1 set this plan actually builds against; widening it
later (a genuine new movement *kind*, not a new business reason) is a migration adding a value to a
`CHECK`, not a redesign. `RECEIPT`/`ISSUE` have no HTTP endpoint in this slice — nothing calls them
yet (`purchasing`'s GRN, `sales`'s delivery); they exist in the published `StockLedger` API for
those modules to call when they land. `ADJUSTMENT_IN`/`OUT` and `TRANSFER_IN`/`OUT` do get HTTP
endpoints now, because they are genuinely standalone inventory operations an admin performs
directly (an opening balance, a stock count correction, moving goods between warehouses) — the same
reasoning that gave `supplier`/`customer` full CRUD before `purchasing`/`sales` existed to call them.

**`reason` becomes a structured `reason_code` plus optional free-text `reason_detail`, not one
free-text field — confirmed directly with the human.** Three real cases drove this: process loss
repacking bulk milk into retail packets (a kilo or two lost to spillage, not a mistake, just
physics), a batch that spoils before or without reaching its printed expiry, and stock that comes
back from a customer with some of it damaged in transit. All three need to be *reportable* — summed
by cause — not re-read as prose one row at a time, which is what "calculation on finance for all of
them" actually requires. The vocabulary: `WASTAGE`, `DAMAGE`, `PROCESS_LOSS`, `EXPIRY`, `THEFT`
(`ADJUSTMENT_OUT` only), `OPENING_BALANCE`, `CUSTOMER_RETURN` (`ADJUSTMENT_IN` only), `RECOUNT`,
`OTHER` (either direction — a stock count can find more or less). `CUSTOMER_RETURN` is a reason code
on a plain `ADJUSTMENT_IN`, not a returns *feature*: spec Q-6 already settles this exact point —
*"signed ledger movements mean returns are data, not a new feature; documents deferred to V1.1"* —
recording that stock physically came back is precisely the data half. A credit-note tied to the
original invoice stays deferred and unbuilt; nothing here needs it to be correct.

This still does not post to the general ledger, for the reason directly above: no caller stands
between this endpoint and `accounting` the way `purchasing`/`sales` normally would. `total_cost`
(already a generated column) is the number `accounting` will read to book `Dr Inventory Loss /
Cr Inventory` for a `WASTAGE`/`DAMAGE`/`PROCESS_LOSS`/`THEFT`/`EXPIRY` movement, or the mirror entry
for a gain — reading and posting it is the very next plan's job, not this one. This slice makes the
number correct and groupable by cause; it does not make the entry post itself.

**Two invariants get only one layer of enforcement, not the usual belt-and-braces, and that is a
deliberate, stated trade, not an oversight:** whether a warehouse permits negative stock
(`organization`'s data) and whether a product is batch-tracked (`catalog`'s data) can only be
checked by calling those modules' published `api/query` — a database `CHECK` would have to cross a
module's schema, which rule 4 forbids more strictly than any single invariant justifies bypassing.
Both stay single-layer, enforced in the aggregate/service only, exactly like every other
cross-module reference in this codebase (`Product`'s `parentProductId` validated the same way).

## In scope

- `inventory.batch`, `inventory.stock_movement`, `inventory.stock_balance`.
- `StockMovement` — append-only, the same mechanism (`platform.forbid_mutation()` trigger) that
  already protects `audit_log`. No `AuditableEntity`: an immutable row extending it would advertise
  an `updated_at`/`@Version` it must never use (guide §6.2's own named trap).
- `StockBalance` — derived, composite-keyed `(warehouse_id, product_id, batch_id)`, `@Version` only,
  no code, no archive/activate — it is not master data, it is a cache the ledger can always rebuild.
- `Batch` — master-data-shaped: `@Version`, audit columns, a `status` of its own
  (`ACTIVE`/`EXPIRED`/`BLOCKED` — not `shared.LifecycleStatus`'s `ACTIVE`/`ARCHIVED`, because a
  batch's lifecycle is genuinely three states, not two).
- Commands: receive / issue (published `StockLedger.post` only — RECEIPT/ISSUE), adjust in/out
  (HTTP), transfer (HTTP) — one service method per command, one transaction, both movements of a
  transfer in the same commit. Adjust/transfer are **HTTP-only as shipped**, not also published:
  they are admin operations, and no module needs to invoke them yet — see the PROGRESS decision
  log, 2026-09-10. Adjust and transfer both carry `Idempotency-Key` (rule 13).
- Moving weighted-average valuation on every receipt (`ADJUSTMENT_IN`, and `RECEIPT` once
  `purchasing` calls it); issues valued at the current average.
- The negative-stock guard, denied by default, checked against `WarehouseQuery.allowsNegativeStock`.
- Published `inventory.api`: `StockLedger` (post a movement, returns the view including computed
  cost), `StockAvailabilityQuery` (on-hand/available by warehouse+product+batch), `BatchQuery`.
- **Tests 2 and 4** — both belong to this module and ship in this slice, not deferred with
  reservations.

## Out of scope

- **`stock_reservation` and its expiry sweep** — see "Why" above. Tracked as the next inventory
  plan, sequenced before `sales` (Phase 5) needs it, same way `supplier` preceded `customer`.
- **FEFO automatic picking** — spec §8.4 names this V1.1 explicitly. The data (`batch.expires_on`)
  already supports it; no picking strategy is built.
- **Expired-batch blocking at the movement level** — spec §8.4 says expiry *reporting* and blocking
  are V1, but blocking needs a real caller (an issue that should be refused against an expired
  batch) to design the refusal shape against. `Batch.status = 'EXPIRED'` exists in this slice, a
  `BLOCKED` status exists for a manual hold; the *automatic* transition and the issue-time check
  are the next inventory plan's job, alongside reservations. Recorded here rather than silently
  dropped, since spec's own wording could be read as promising it now.
- **Partitioning `stock_movement`** — spec §7.4 explicitly defers this; the `occurred_at` column
  already makes it a migration rather than a redesign later.
- **`RECEIPT`/`ISSUE` HTTP endpoints** — no caller yet; published-API only, per "Why" above.
- **`StockLedger.reverse`** — spec §5.1 lists the published contract as "post/reverse". Deferred:
  a reversal needs a `reversal_of_id` column and a source-doc convention best designed against a
  real caller (a purchasing GRN cancellation, a sales delivery reversal), and the aggregate's
  own append-only shape already makes a manual correcting `ADJUSTMENT` possible in the meantime.
  Arrives with `purchasing`. Recorded in the PROGRESS decision log, 2026-09-10.
- **A published way to create a batch** — `purchasing` receiving a batch-tracked product will need
  one; `BatchQuery` is read-only today. Noted for the `purchasing` plan (it may want a
  `BatchCommand` in `inventory.api.command`).
- **`StockAvailabilityQuery` across warehouses / batches** — `onHand(w, p, null)` addresses one
  balance row, not a sum. A sales availability check needs the cross-batch sum with a
  reservation-aware definition of "available"; it arrives with `sales`, alongside the reservation
  slice. `stock_balance_available_idx` is built now (spec §7.4) for that caller.
- Cost layers, FIFO, any second valuation strategy, or a `ValuationMethod` enum — `CLAUDE.md`'s own
  "do not" list.
- Landed cost, serial numbers, bin-level locations — `CLAUDE.md`'s deferred-scope list.

## Schema — `V9__inventory.sql`

```sql
CREATE SCHEMA IF NOT EXISTS inventory;  -- already declared in V1; CREATE TABLE targets it directly

-- ---------------------------------------------------------------- batch
--
-- Master-data-shaped, not append-only: manufactured_on/expires_on are corrected the way any other
-- master-data field is, and status moves ACTIVE -> EXPIRED (a scheduled check, next plan) or
-- ACTIVE -> BLOCKED (a manual hold, e.g. a recall). No FK to catalog.product (rule 4) — product_id
-- is a plain uuid, validated against ProductQuery.existsAndActive in the service.

CREATE TABLE inventory.batch
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    product_id      uuid         NOT NULL,
    batch_no        varchar(50)  NOT NULL,
    manufactured_on date,
    expires_on      date,
    status          varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,

    CONSTRAINT batch_no_unique UNIQUE (product_id, batch_no),
    CONSTRAINT batch_status_valid CHECK (status IN ('ACTIVE', 'EXPIRED', 'BLOCKED')),
    CONSTRAINT batch_expiry_not_before_manufacture
        CHECK (expires_on IS NULL OR manufactured_on IS NULL OR expires_on >= manufactured_on)
);

CREATE INDEX batch_product_expiry_idx ON inventory.batch (product_id, expires_on);

-- ---------------------------------------------------------------- stock_movement
--
-- Append-only, the sole source of truth (spec §8.1). Quantity is SIGNED — positive for the three
-- *_IN/RECEIPT types, negative for the three *_OUT/ISSUE types — enforced below, not left to
-- convention. total_cost is a generated column: quantity and unit_cost determine it completely,
-- and a generated column removes the whole class of bug where the application computes it wrong.
-- No AuditableEntity/updated_at/@Version — an immutable row must not carry an update path
-- (guide §6.2). No FK to warehouse/product/batch across modules (rule 4) or across schemas here
-- either, deliberately: even the intra-module reference to inventory.batch stays a plain uuid,
-- because a movement for an untracked product has no batch row to reference at all.

CREATE TABLE inventory.stock_movement
(
    id              uuid PRIMARY KEY      DEFAULT uuidv7(),
    warehouse_id    uuid          NOT NULL,
    product_id      uuid          NOT NULL,
    -- Never NULL: an untracked product's movements carry the nil-uuid sentinel, exactly as
    -- stock_balance does, so a replay GROUP BY the triple joins the two tables cleanly (test 2).
    batch_id        uuid          NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    quantity        numeric(19, 6) NOT NULL,
    unit_cost       numeric(19, 4) NOT NULL,
    total_cost      numeric(19, 4) GENERATED ALWAYS AS (round(quantity * unit_cost, 4)) STORED,
    movement_type   varchar(20)   NOT NULL,
    -- reason_code is mandatory for the two ADJUSTMENT_* types (Phase 3 checklist: "reason
    -- mandatory") and null for every other type, where the source document is the reason. It is
    -- the thing a report groups and sums by — WASTAGE this month, DAMAGE this quarter — so it is a
    -- fixed vocabulary, not prose. reason_detail is always-optional free text elaborating on the
    -- code (which drum, which delivery, which customer) — never a substitute for it.
    reason_code     varchar(30),
    reason_detail   varchar(500),
    source_doc_type varchar(50)   NOT NULL,
    source_doc_id   uuid          NOT NULL,
    occurred_at     timestamptz   NOT NULL,
    created_at      timestamptz   NOT NULL DEFAULT now(),
    created_by      uuid,

    CONSTRAINT stock_movement_quantity_not_zero CHECK (quantity <> 0),
    CONSTRAINT stock_movement_unit_cost_not_negative CHECK (unit_cost >= 0),
    CONSTRAINT stock_movement_type_valid CHECK (movement_type IN
        ('RECEIPT', 'ISSUE', 'ADJUSTMENT_IN', 'ADJUSTMENT_OUT', 'TRANSFER_IN', 'TRANSFER_OUT')),
    CONSTRAINT stock_movement_sign_matches_type CHECK (
        (movement_type IN ('RECEIPT', 'ADJUSTMENT_IN', 'TRANSFER_IN') AND quantity > 0) OR
        (movement_type IN ('ISSUE', 'ADJUSTMENT_OUT', 'TRANSFER_OUT') AND quantity < 0)),
    CONSTRAINT stock_movement_reason_code_required_for_adjustment CHECK (
        movement_type NOT IN ('ADJUSTMENT_IN', 'ADJUSTMENT_OUT') OR reason_code IS NOT NULL),
    -- The fixed vocabulary itself, and which half of it belongs to which direction. RECOUNT and
    -- OTHER are the two reasons a count can go either way; everything else is one-directional —
    -- WASTAGE on an ADJUSTMENT_IN, or OPENING_BALANCE on an ADJUSTMENT_OUT, is nonsense the
    -- database refuses to store even if the aggregate's own check is ever bypassed.
    CONSTRAINT stock_movement_reason_code_valid CHECK (reason_code IS NULL OR reason_code IN (
        'WASTAGE', 'DAMAGE', 'PROCESS_LOSS', 'EXPIRY', 'THEFT',
        'OPENING_BALANCE', 'CUSTOMER_RETURN', 'RECOUNT', 'OTHER')),
    CONSTRAINT stock_movement_reason_code_matches_direction CHECK (
        reason_code IS NULL OR
        (movement_type = 'ADJUSTMENT_OUT' AND reason_code IN
            ('WASTAGE', 'DAMAGE', 'PROCESS_LOSS', 'EXPIRY', 'THEFT', 'RECOUNT', 'OTHER')) OR
        (movement_type = 'ADJUSTMENT_IN' AND reason_code IN
            ('OPENING_BALANCE', 'CUSTOMER_RETURN', 'RECOUNT', 'OTHER')))
);

CREATE INDEX stock_movement_ledger_idx
    ON inventory.stock_movement (warehouse_id, product_id, occurred_at);
-- The GET /movements keyset page: filtered by warehouse, ordered (occurred_at, id) DESC — a
-- warehouse-only page cannot skip the product_id in the middle of the ledger index.
CREATE INDEX stock_movement_page_idx
    ON inventory.stock_movement (warehouse_id, occurred_at DESC, id DESC);
CREATE INDEX stock_movement_source_doc_idx
    ON inventory.stock_movement (source_doc_type, source_doc_id);
-- Serves "total wastage value this quarter" and similar — the query "calculation on finance"
-- actually needs, once accounting or a report runs it. Partial: most movements have no reason_code
-- at all, so indexing only the rows that do keeps this cheap on a table spec §7.4 already expects
-- to grow without bound.
CREATE INDEX stock_movement_reason_code_idx
    ON inventory.stock_movement (reason_code, occurred_at) WHERE reason_code IS NOT NULL;

CREATE TRIGGER stock_movement_append_only
    BEFORE UPDATE OR DELETE
    ON inventory.stock_movement
    FOR EACH ROW
EXECUTE FUNCTION platform.forbid_mutation();

-- ---------------------------------------------------------------- stock_balance
--
-- Derived, rebuildable by replaying stock_movement (spec §8.2 — test 2 is exactly this claim).
-- Composite PK, not a uuidv7 id: this row's identity IS the (warehouse, product, batch) triple.
-- batch_id defaults to the nil uuid, never NULL, for an untracked product — NULL in a primary key
-- does not give the uniqueness this table needs (spec §7.3's own stated reason). quantity_reserved
-- defaults to and stays 0 in this slice; the column exists now so the next plan's reservations
-- migrate onto it as an UPDATE, not a schema change.

CREATE TABLE inventory.stock_balance
(
    warehouse_id      uuid          NOT NULL,
    product_id        uuid          NOT NULL,
    batch_id          uuid          NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    quantity_on_hand  numeric(19, 6) NOT NULL DEFAULT 0,
    quantity_reserved numeric(19, 6) NOT NULL DEFAULT 0,
    avg_unit_cost     numeric(19, 4) NOT NULL DEFAULT 0,
    total_value       numeric(19, 4)
        GENERATED ALWAYS AS (round(quantity_on_hand * avg_unit_cost, 4)) STORED,
    version           bigint        NOT NULL DEFAULT 0,

    PRIMARY KEY (warehouse_id, product_id, batch_id),
    CONSTRAINT stock_balance_reserved_not_negative CHECK (quantity_reserved >= 0),
    -- GREATEST(…, 0) is load-bearing: a warehouse with allow_negative_stock = true legitimately
    -- drives on-hand below zero, and a plain `quantity_reserved <= quantity_on_hand` would then
    -- read `0 <= -5` and reject the write, making that policy unusable. On-hand going negative is
    -- still NOT enforced here — that needs organization.warehouse's flag, a different module's
    -- schema a CHECK cannot reach. Single-layer, in StockBalance.issue(). See "Why".
    CONSTRAINT stock_balance_reserved_not_exceeding_on_hand
        CHECK (quantity_reserved <= GREATEST(quantity_on_hand, 0)),
    CONSTRAINT stock_balance_avg_cost_not_negative CHECK (avg_unit_cost >= 0)
);

-- On-hand of one product across every warehouse — for a sales availability check and a reorder
-- report. No caller yet; lands with StockAvailabilityQuery's cross-warehouse method (with sales).
CREATE INDEX stock_balance_available_idx
    ON inventory.stock_balance (product_id) WHERE quantity_on_hand > 0;
```

No FK from `warehouse_id`/`product_id`/`batch_id` (movement, balance) or `product_id` (batch) to
`organization.warehouse`/`catalog.product` — cross-module, plain `uuid`, no constraint (rule 4).
Existence and the negative-stock/batch-tracked flags are validated in the service through
`WarehouseQuery`/`ProductQuery`.

## Aggregates and invariants

| Aggregate | Invariants |
|---|---|
| `StockMovement` | Immutable once created — no `update`, ever; `quantity` non-zero and its sign matches `movementType` (aggregate **and** the database `CHECK`, belt-and-braces); `unitCost` not negative; `reasonCode` required for the two `ADJUSTMENT_*` types and must be valid for that direction — `RECOUNT`/`OTHER` either way, everything else one-directional (aggregate **and** database) — a direction mismatch is `INVENTORY.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION`, not a silently accepted code; `reasonDetail` is always optional free text, never validated for content; `totalCost` is never set by the aggregate — the database computes it, so there is no path for the two to disagree. |
| `StockBalance` | `quantityOnHand` never goes negative unless the owning warehouse allows it — checked via `WarehouseQuery.allowsNegativeStock`, single-layer (see "Why"); `quantityReserved` never negative and never exceeds `quantityOnHand` (aggregate **and** database); `avgUnitCost` recomputed on every receiving movement by the moving-average formula (spec §8.5), left unchanged by an issuing movement; `avgUnitCost` never negative. |
| `Batch` | `batchNo` unique within its product; `expiresOn` not before `manufacturedOn` when both are present (aggregate **and** database); a movement against a batch-tracked product requires a real, active batch — checked via `ProductQuery.isBatchTracked`, single-layer (see "Why"); an issue against an `EXPIRED`/`BLOCKED` batch is refused (the block itself, not the automatic expiry transition — see "Out of scope"). |

**The concurrency mechanism spec §14.2 names for "two deliveries issue the last unit," applied
here to adjustments and transfers (the only issuing operations this slice exposes):** `@Version` on
`StockBalance` is the baseline for every write. A hot SKU escalates to `SELECT ... FOR UPDATE` on
the balance row before adjusting it, and a **transfer locks its two balance rows in a fixed order —
by `(warehouse_id, product_id, batch_id)` — regardless of which is source and which is
destination**, so a concurrent transfer running the opposite direction on the same product cannot
deadlock against it. The loser of a genuine race sees `409 INSUFFICIENT_STOCK` after one bounded
retry, per spec's own table — not a version-conflict message that gives no actionable next step.

## API surface

```
POST   /api/v1/inventory/adjustments        Idempotency-Key: <required> (rule 13)
       body: {warehouseId, productId, batchId?, quantity (signed), unitCost,
              reasonCode, reasonDetail?, occurredAt?}
       — quantity>0 posts ADJUSTMENT_IN, quantity<0 posts ADJUSTMENT_OUT; reasonCode is required
       (400 if absent) and must be valid for that direction — a WASTAGE on a positive quantity is
       refused with INVENTORY.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION (400), not sign-flipped.
       reasonDetail is optional. occurredAt is NOT defaulted in the request record (so a client's
       retry hashes identical for the idempotency guard); the service stamps now() when absent.
       Response 201, body a single StockMovementView. A missing Idempotency-Key is 428; the same
       key replayed returns the first result and writes nothing.

POST   /api/v1/inventory/transfers          Idempotency-Key: <required>
       body: {productId, batchId?, quantity (positive), fromWarehouseId, toWarehouseId, occurredAt?}
       — posts one TRANSFER_OUT and one TRANSFER_IN, same transaction, sharing a generated
       source_doc_id (source_doc_type "TRANSFER"). Response 201, body {out, in} (TransferResultView,
       not a bare array).

POST   /api/v1/inventory/batches            (no Idempotency-Key — batch_no uniqueness catches a dup)
       body: {productId, batchNo, manufacturedOn?, expiresOn?}
GET    /api/v1/inventory/batches/{id}
GET    /api/v1/inventory/batches?productId=&includeInactive=false
       — ACTIVE only by default; includeInactive=true adds EXPIRED/BLOCKED. A product accrues one
       EXPIRED batch per run forever, so the unfiltered list is opt-in.
POST   /api/v1/inventory/batches/{id}/block      (ACTIVE -> BLOCKED; a manual hold, e.g. a recall)
POST   /api/v1/inventory/batches/{id}/activate   (BLOCKED -> ACTIVE only; EXPIRED is terminal)

GET    /api/v1/inventory/balances?warehouseId=&productId=&batchId=
       — one row if batchId is also given, otherwise every batch's balance for that product in
       that warehouse (untracked products: the single nil-batch row).
GET    /api/v1/inventory/movements?warehouseId=&productId=&reasonCode=&from=&to=&cursorOccurredAt=&cursorId=
       — the ledger, keyset-paginated on (occurred_at, id) DESC — business time first, so a
       backdated stock count reads in its business position (rule 9), not its insertion position.
       stock_movement_page_idx covers that order. Response {entries, nextCursorOccurredAt,
       nextCursorId}; the cursor pair is null when exhausted. from/to are full ISO-8601 instants
       and filter on occurred_at. reasonCode filters to one cause — "every WASTAGE movement this
       month". Not a report/aggregation endpoint (CLAUDE.md defers reporting); it returns rows.
```

Published `inventory.api`:

```java
public interface StockLedger {
    /** RECEIPT or ISSUE — the two types with no HTTP endpoint in this slice. */
    StockMovementView post(PostMovementCommand command);
}

public interface StockAvailabilityQuery {
    BigDecimal onHand(UUID warehouseId, UUID productId, UUID batchId);
    BigDecimal available(UUID warehouseId, UUID productId, UUID batchId);  // on-hand - reserved
}

public interface BatchQuery {
    Optional<BatchView> findById(UUID id);
    boolean existsAndActive(UUID id);
}
```

Published `inventory.api.type`:

```java
/**
 * Why a stock adjustment happened — the vocabulary a report, and eventually accounting's posting,
 * groups by. WASTAGE/DAMAGE/PROCESS_LOSS/EXPIRY/THEFT are ADJUSTMENT_OUT only; OPENING_BALANCE and
 * CUSTOMER_RETURN are ADJUSTMENT_IN only; RECOUNT and OTHER are valid either direction, because a
 * physical count can find more stock or less. Enforced identically by a database CHECK — this enum
 * and that constraint must never drift, and adding a value means updating both in the same commit.
 */
public enum AdjustmentReason {
    WASTAGE, DAMAGE, PROCESS_LOSS, EXPIRY, THEFT,
    OPENING_BALANCE, CUSTOMER_RETURN,
    RECOUNT, OTHER
}
```

## Error codes

As shipped (some names moved from this draft during implementation — see the PROGRESS decision
log, 2026-09-10):

`InventoryError`: `MOVEMENT_INVALID_TYPE_FOR_ENDPOINT` (`StockLedger.post` given anything but
`RECEIPT`/`ISSUE` — a 400, `Problem.VALIDATION`), `ADJUSTMENT_REASON_INVALID_FOR_DIRECTION` (a
`WASTAGE` on a positive quantity, an `OPENING_BALANCE` on a negative one — 400, not the 409 this
draft first guessed), `INSUFFICIENT_STOCK` (an issue would take a deny-negative warehouse below
zero — `NEGATIVE_STOCK_DENIED` was dropped: without reservations the two conditions are
indistinguishable), `SAME_WAREHOUSE_TRANSFER` (400), `BATCH_NOT_FOUND` (also a batch that belongs
to another product — same code as a nonexistent id, rule 16), `BATCH_NO_TAKEN` (a duplicate batch
number for one product — 409; renamed from `BATCH_CODE_TAKEN`, a batch has a *number*, not a
`Code`), `BATCH_REQUIRED`, `BATCH_NOT_ACTIVE` (issue against `EXPIRED`/`BLOCKED`), `BATCH_EXPIRED`
(`EXPIRED` is terminal — cannot be blocked or reactivated), `BATCH_ALREADY_ACTIVE`,
`WAREHOUSE_NOT_FOUND` (404 — an out-of-scope warehouse read, rule 16; distinct from
`WAREHOUSE_INACTIVE`, the 409 write-time precondition), `WAREHOUSE_INACTIVE`, `PRODUCT_INACTIVE`
(product missing, archived, **or belonging to another organization than the warehouse** — one code
so the response is not a cross-organization existence oracle).

## Permissions

`InventoryPermission`: `INVENTORY.READ`, `INVENTORY.ADJUST` (also covers batch create/block/
activate — the same "managing a sub-resource falls under the one permission that manages its
parent" reasoning `catalog`/`supplier`/`customer` already use), `INVENTORY.TRANSFER`.
`INVENTORY.ADJUST` is spec §12.1's own worked example for what a permission code looks like — this
plan uses that exact name, not a coincidence.

Scope is `WAREHOUSE` — the finest `ScopeType` that already exists, and the natural unit ("this
person may adjust stock in warehouse X"). A transfer checks `INVENTORY.TRANSFER` at **both** the
source and destination warehouse scopes; moving stock into a warehouse the caller does not manage
is exactly the leak scope checking exists to close. Batch operations resolve scope indirectly,
through `ProductQuery.organizationOf` then `ScopeRef.organization(...)` — a batch has no warehouse
of its own, only a product, the same indirect-scope pattern nothing else in this codebase has
needed yet because every other module's aggregates carry their own scope column directly.

## Tests, and which of the nine they touch

- **Test 2 — ledger reconciliation.** Seed a series of movements across several warehouses/products/
  batches with raw SQL, then assert `SUM(quantity) GROUP BY (warehouse_id, product_id, batch_id)`
  equals every `stock_balance` row's `quantity_on_hand` exactly. Run once as a normal test; the
  scheduled production version of this same query is the next plan's job (it needs a job package
  that does not exist yet, and one scheduled job alone does not justify creating it — same
  restraint `identity`'s `SessionPruner` placement already documents).
- **Test 4 — concurrency, real two-thread proof.** Two threads post `ADJUSTMENT_OUT` for the last
  unit of a product simultaneously (`CountDownLatch`-synchronised start, the exact pattern already
  used for the price-race and idempotency concurrency tests in this codebase). Exactly one succeeds;
  the other gets `409 INSUFFICIENT_STOCK`; `quantity_on_hand` never goes negative. A second variant
  proves the transfer lock ordering: two transfers in opposite directions on the same product,
  launched simultaneously, complete without deadlock.
- `InventoryRulesTest` — aggregate invariants with no database: sign-matches-type, reason-code
  required for both adjustment directions, reason-code direction validity (`WASTAGE` rejected on a
  positive quantity, `OPENING_BALANCE` rejected on a negative one, `RECOUNT`/`OTHER` accepted
  either way), batch expiry-not-before-manufacture, moving-average arithmetic on a sequence of
  receipts (a worked numeric example, not just "it runs").
- `InventoryApiIT` — the full HTTP surface: adjustments (in and out, every reason code at least
  once), a direction-mismatched reason code rejected with `ADJUSTMENT_REASON_INVALID_FOR_DIRECTION`,
  transfers, batch lifecycle, the `?batchId=`/`?reasonCode=` and whole-product balance queries, the
  paginated movement ledger.
- `InventoryPublishedApiIT` — `StockLedger.post` (both `RECEIPT` and `ISSUE`, since nothing else
  calls them yet), `StockAvailabilityQuery`, `BatchQuery`, all seeded with raw SQL.
- `InventoryIsolationIT` — **test 6, seventh module.** A `WAREHOUSE`-scoped grant in warehouse A
  cannot adjust or read balances in warehouse B by direct id.
- **Test 7 — immutability**, proven directly: raw SQL `UPDATE`/`DELETE` against
  `inventory.stock_movement` fails at the database, same shape as `audit_log`'s existing proof.
- The database `CHECK` half of every belt-and-braces invariant above gets its own raw-SQL test,
  bypassing the service — the same discipline `catalog`'s `product_shelf_life_required_if_tracked`
  test already established.

## How the human verifies it by hand

`IDEM()` is shorthand for a fresh `Idempotency-Key` header — every state-changing call needs one
(rule 13). In bash: `IDEM() { echo "-H Idempotency-Key:$(uuidgen)"; }`.

```bash
# a batch-tracked product needs a batch before it can receive stock
curl -s -X POST localhost:8080/api/v1/inventory/batches \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"productId":"'$MILK_ID'","batchNo":"B2026-09-09","manufacturedOn":"2026-09-09",
       "expiresOn":"2026-09-16"}'

# opening balance: 500L of milk into the Dhaka warehouse, this batch
curl -s -X POST localhost:8080/api/v1/inventory/adjustments $(IDEM) \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"warehouseId":"'$DHAKA_WH'","productId":"'$MILK_ID'","batchId":"'$BATCH_ID'",
       "quantity":500,"unitCost":45.50,"reasonCode":"OPENING_BALANCE"}'

curl -s "localhost:8080/api/v1/inventory/balances?warehouseId=$DHAKA_WH&productId=$MILK_ID" \
  -H "Authorization: Bearer $ADMIN_TOKEN"
  # -> quantityOnHand: 500, avgUnitCost: 45.5000, totalValue: 22750.0000

# replay the SAME key — no second movement, the first result comes back
KEY=$(uuidgen)
for i in 1 2; do curl -s -X POST localhost:8080/api/v1/inventory/adjustments \
  -H "Idempotency-Key:$KEY" -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"warehouseId":"'$DHAKA_WH'","productId":"'$MILK_ID'","batchId":"'$BATCH_ID'",
       "quantity":100,"unitCost":45.50,"reasonCode":"OPENING_BALANCE"}'; echo; done
  # -> both responses identical, same movement id; on-hand rose by 100, not 200

# a second receipt at a different cost — proves the moving average
curl -s -X POST localhost:8080/api/v1/inventory/adjustments $(IDEM) \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"warehouseId":"'$DHAKA_WH'","productId":"'$MILK_ID'","batchId":"'$BATCH_ID'",
       "quantity":400,"unitCost":47.50,"reasonCode":"OPENING_BALANCE",
       "reasonDetail":"Higher-cost delivery"}'
  # -> avgUnitCost moves toward 47.50, weighted by the running quantity

# 1.5kg lost repacking this batch into retail packets — a real cost, now a reportable cause
curl -s -X POST localhost:8080/api/v1/inventory/adjustments $(IDEM) \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"warehouseId":"'$DHAKA_WH'","productId":"'$MILK_ID'","batchId":"'$BATCH_ID'",
       "quantity":-1.5,"unitCost":46.50,"reasonCode":"PROCESS_LOSS",
       "reasonDetail":"Spillage repacking into 1kg/500g packets"}'

# a WASTAGE reason on a positive quantity — the direction is wrong, and it is refused
curl -s -X POST localhost:8080/api/v1/inventory/adjustments $(IDEM) \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"warehouseId":"'$DHAKA_WH'","productId":"'$MILK_ID'","batchId":"'$BATCH_ID'",
       "quantity":10,"unitCost":45.50,"reasonCode":"WASTAGE"}'
  # -> 400 INVENTORY.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION (Problem.VALIDATION)

# every WASTAGE movement this month — from/to are full ISO-8601 instants
curl -s "localhost:8080/api/v1/inventory/movements?warehouseId=$DHAKA_WH&reasonCode=WASTAGE&from=2026-09-01T00:00:00Z&to=2026-09-30T23:59:59Z" \
  -H "Authorization: Bearer $ADMIN_TOKEN"

# an issue larger than what's on hand, on a warehouse that denies negative stock
curl -s -X POST localhost:8080/api/v1/inventory/adjustments $(IDEM) \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"warehouseId":"'$DHAKA_WH'","productId":"'$MILK_ID'","batchId":"'$BATCH_ID'",
       "quantity":-5000,"unitCost":0,"reasonCode":"RECOUNT","reasonDetail":"Testing the guard"}'
  # -> 409 INVENTORY.INSUFFICIENT_STOCK  (a warehouse with allow_negative_stock=true would 201
  #    here and the balance would go negative)

# move 100L to the Chattogram warehouse — response is {out:{...}, in:{...}}
curl -s -X POST localhost:8080/api/v1/inventory/transfers $(IDEM) \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"productId":"'$MILK_ID'","batchId":"'$BATCH_ID'","quantity":100,
       "fromWarehouseId":"'$DHAKA_WH'","toWarehouseId":"'$CTG_WH'"}'

curl -s "localhost:8080/api/v1/inventory/movements?warehouseId=$DHAKA_WH&productId=$MILK_ID" \
  -H "Authorization: Bearer $ADMIN_TOKEN"
  # -> the ledger for this warehouse/product, newest business time first, {entries, nextCursor*}

# and separately, that the raw CHECK fires bypassing the service entirely:
psql -c "INSERT INTO inventory.stock_movement
         (warehouse_id, product_id, quantity, unit_cost, movement_type, source_doc_type, source_doc_id, occurred_at)
         VALUES ('$DHAKA_WH', '$MILK_ID', -10, 5, 'RECEIPT', 'TEST', gen_random_uuid(), now());"
  # -> ERROR: violates check constraint "stock_movement_sign_matches_type"
```

## Open questions

None blocking. The reservation-deferral is the one real fork, already confirmed with reasoning
above rather than asked about as a question — it changes what ships in *this* slice, not the
module's eventual shape, and the schema (`quantity_reserved` already on `stock_balance`) does not
foreclose it.

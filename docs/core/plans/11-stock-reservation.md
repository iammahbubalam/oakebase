# Plan 11 — stock_reservation (inventory's reservation lifecycle)

Status: **implemented · 2026-09-15**, `V11__stock_reservation.sql` + `inventory/**`, full
`mvn clean verify` green (875 tests: 318 unit, 557 integration). Originally "draft for review ·
2026-09-14, revised same day after a three-agent design review" (`business-scenario-simulator`,
`business-rules-auditor`, `database-design-auditor`) run against the first draft, before any code
existed — all three executed or empirically verified their findings against the real, shipped
`inventory` module and a throwaway Postgres 18 instance. **18 real defects found in the first
draft, all fixed below; three recorded as open questions for explicit sign-off rather than decided
unilaterally.** See "Design review" at the end for the findings-to-fix map, and "Implementation
notes" for two further deviations found while building it.

## Why, and what's already decided

Plan 09 shipped `inventory`'s ledger core and deliberately deferred three things to "the next
inventory plan": `stock_reservation` itself, the automatic `Batch` expiry transition, and the
issue-time block against an expired/blocked batch. All three land here, together, because they
share one mechanism — a scheduled sweep — and the reservation table's own index list (spec §7.4)
was already built in `V9__inventory.sql` waiting for this slice.

**`sales` still does not exist. That was plan 09's stated reason to defer — why is building this
now still right?** `docs/core/PROGRESS.md` sequences this plan before `sales`, same as `supplier`
before `customer`. But the first draft of this plan tested that reasoning too hard: it assumed
spec §4.4/§8.3/§10.2/§14.2 naming every field and call meant the contract was fully pinned. The
design review proved otherwise — a live walkthrough of an order-to-cash day surfaced three
places where the published contract will need a **breaking change** the moment `sales` actually
calls it (partial consume, `consume`'s missing business-date/document, `source_doc_line_id`). Those
are fixed below, in the contract itself, before anything ships — which is exactly what building
ahead of the caller is supposed to buy: cheaper to fix in a plan document than in a migration
against live data.

**`reserve()` returns a *list* of reservations, not one — confirmed by the sequence diagram's own
wording ("`I-->>S: reservation ids`", plural).** A batch-tracked product's available stock can be
spread across several batches; reserving 100 units when the earliest-expiry batch only has 60
available means two rows — 60 against that batch, 40 against the next — not a refusal. This is
FEFO's actual mechanism, not a separate feature: **picking the earliest-expiry batch(es) able to
cover the request is what `reserve()` has to do the moment it supports batch-tracked products at
all.** Spec §8.4 lists "FEFO automatic picking" as a V1.1 line item in the abstract; in practice,
for this business, there is no other defensible batch order — the design review's scenario-simulator
confirmed FEFO picked and split correctly against real seeded data (60 from the near-expiry batch,
then 400 from the next) and called it "exactly what a perishables business wants." Flagging this as
a deviation from the letter of spec's V1/V1.1 split, raised here rather than silently decided.

**FEFO now carries a mechanical shelf-life floor: a candidate batch whose `expires_on` falls before
the reservation's own `expires_at` is skipped.** The first draft had no floor at all — the design
review's business-rules-auditor and scenario-simulator both found the same failure by different
routes: FEFO deliberately picks the *nearest-expiry* batch, which is also the batch most likely to
expire before delivery, so the default outcome for a short-shelf-life product was a reservation that
could never be consumed once the batch swept to `EXPIRED` — sterilising the stock instead of freeing
it. The floor is arithmetic, not policy, and closes it. A *commercial* floor (a customer's
contractual minimum remaining shelf life, common in modern-trade FMCG) is a different, real thing —
confirmed general practice, not confirmed against any specific Bangladeshi retailer's actual terms
— and stays an explicit open question below rather than a guess.

**No HTTP endpoint for `reserve`/`consume`/`release` — published-API only, same discipline plan 09
used for `RECEIPT`/`ISSUE`.** A reservation only ever makes sense tied to an order that does not
exist yet. One read-only `GET` ships, scoped like every other inventory read (see API surface).

**Locking reuses `StockBalanceRepository.findForUpdate` (`PESSIMISTIC_WRITE`)** — the same
mechanism `adjust`/`transfer` already use, which is what makes spec §14.2's "reservation vs.
adjustment — same balance row lock" true for free. The first draft's lock *order* for a multi-batch
FEFO reservation was wrong, though: it sorted by `expires_on`, which `Batch`'s own javadoc states is
mutable master data — a corrected expiry date between two concurrent `reserve()` calls' candidate
loads inverts their lock order and deadlocks, the same class of bug the shipped `transfer()` avoids
by locking on immutable UUID instead. Fixed below: FEFO *selects* by `expires_on ASC` (the business
rule) but *locks* the resulting candidate set sorted by `batch_id` (an immutable tiebreak).

**`INSUFFICIENT_STOCK` is reused for a reservation shortfall, not a new error code** — but its
shipped description ("would take the warehouse below zero on hand") is now actively false for the
far more common trigger ("plenty on hand, all of it reserved for someone else"), and it carried no
number a rep could act on. Both fixed below: the description is rewritten to cover both conditions,
and the `DomainException` details payload now always carries `onHand`/`reserved`/`available`/
`requested`.

**`stock_balance_reserved_not_exceeding_on_hand` (`V9`) is dropped, not extended.** All three review
agents independently found the same defect by different routes: the moment `quantity_reserved`
becomes non-zero, this constraint refuses (a) `consume()` itself, if `reserved` is decremented after
the ISSUE post instead of before, (b) an ordinary wastage/damage adjustment on any product with an
open order, and (c) a warehouse's own `allow_negative_stock` policy, because `GREATEST(on_hand, 0)`
silently pins the ceiling to 0 the instant any reservation exists. It was correct while
`quantity_reserved` was hard-wired to 0 (as `V9`'s own comment says); it is a liability the moment
this plan writes to that column. See "Fixed" #2 below for the replacement single-layer check and the
explicit policy question it exposes.

**Reservation status is a four-value state machine — `ACTIVE`, `CONSUMED`, `RELEASED`, `EXPIRED` —
matching `varchar` + `CHECK`, not a Postgres enum (convention table).** Every non-`ACTIVE` value is
terminal. `stock_reservation` is **not** append-only (rule 3's named list is `journal_entry`,
`journal_line`, `stock_movement`, `audit_log`, `payment_allocation` — this table is not on it): a
reservation's whole point is to change state under `@Version`, the same as `Batch`.

**`Batch` gets an `expire()` aggregate method and its own sweep — only `ACTIVE` batches transition,
never `BLOCKED` ones.** Reviewed and confirmed correct by two of the three audits: a `BLOCKED`
batch already refuses every issue; auto-relabelling it `EXPIRED` would erase *why* it's unavailable
(a recall, not a shelf-life problem) for no behavioural gain, and would blur a distinction a
regulator or a supplier claim may need. Kept as originally designed.

**Reservation `expires_at` is caller-supplied, not computed by `inventory`, and must be strictly in
the future at reserve time** (new — the design review's timezone-slip scenario: a `sales`-side
Asia/Dhaka-vs-UTC mistake handing `inventory` a past instant would have the reservation swept on the
very next sweeper run with the order screen never told). The value itself stays the caller's policy
decision; only "is this even a real future instant" is checked here.

## In scope

- `inventory.stock_reservation` table and a rich `Reservation` aggregate (rule 17): `reserve`
  (factory), `consume` (full and partial), `release`, `expire` — the last called only by the
  sweeper.
- `ReservationService` (`api/command`): `reserve`, `consume`, `release` — same "no authorization,
  the calling module already checked" contract as `StockLedger`.
- `ReservationQuery` (`api/query`): lookup by source document (and now source document *line*),
  existence/status checks, and a by-batch lookup for recall support.
- `StockAvailabilityQuery.available` becomes the real subtraction (`on_hand − reserved`). A new
  `availableAcrossBatches(warehouseId, productId)` sums availability across every `ACTIVE` batch
  **and the nil-sentinel row for an untracked product** — the first draft's version silently
  returned zero for every untracked SKU, found live in the scenario walkthrough.
- `Batch.expire()` and a scheduled `BatchExpirySweeper` — which now also finds and flags any
  `ACTIVE` reservation still pinned to the batch it just expired, rather than stranding it silently.
- A scheduled `ReservationExpirySweeper` (`SessionPruner`'s shape: `@Scheduled`, bounded batch per
  run, one reservation per transaction, an `audit_log` row per run summarising what moved — the
  first draft's sweeps were silent, and "a stock hold vanished at 02:00 with nothing to ask" was
  named directly as a real support cost).
- The issue-time block against an expired/blocked batch, confirmed genuinely wired (walked live:
  `consume` against a swept-`EXPIRED` batch correctly refuses with `BATCH_NOT_ACTIVE`).
- A reservation-aware issue path: `StockLedger`'s published contract gains the ability to say "this
  ISSUE draws down an existing reservation" so an *unreserved* issue (a walk-in cash sale, a manual
  adjustment) cannot silently eat stock someone else's confirmed order is holding — found live: a
  110-pack walk-in sale against 115 reserved packs was refused, but only by an opaque database
  constraint, not a decision anyone made.
- One HTTP endpoint: `GET /api/v1/inventory/reservations` — `warehouseId` **required** (matching
  every other inventory read's scope shape; the first draft made it optional, which would have let
  a branch-scoped caller list the whole deployment's reservations, test 6's exact defect class),
  keyset-paginated like `GET /movements`, backed by a real index.
- Tests 2 and 4's reservation-specific instance (below).

## Out of scope

- **Any real `sales`/`purchasing` caller.**
- **A configurable customer-specific minimum-shelf-life-on-delivery percentage** ("75%/two-thirds
  remaining" is common FMCG modern-trade practice, not confirmed against this business's actual
  contracts). The plan now enforces the *mechanical* floor (never hand out an already-past-its-date
  delivery); the *commercial* floor is open question 1, below.
- **A reservation cancellation HTTP endpoint.** No admin use case exists without an order to
  cancel against; `release` stays published-API-only.
- **Multi-warehouse fallback.** `reserve` never searches beyond the warehouse it is given.
- **An outbox event for reservation expiry.** Spec's `outbox` mechanism is unbuilt project-wide.
  The sweep's `audit_log` row plus the paginated `GET .../reservations?status=EXPIRED` filter is
  the honest V1 answer to "how would anyone find out" — stated plainly rather than left implicit,
  per the design review's finding that this was previously unstated, not merely deferred.
- **Auto-shrinking a reservation to let an adjustment through.** See open question 2.
- **General-purpose allocation/picking strategies beyond FEFO**, or any exposed `ValuationMethod`-
  style strategy enum — `CLAUDE.md`'s own "do not" list.
- **`GET /api/v1/inventory/batches/expiring`** (a near-expiry report, spec §7.4's other named
  purpose for `batch_product_expiry_idx`). Real gap, correctly named by the design review as
  belonging to *a* plan — recorded here as deferred to the same slice that builds `sales`'s
  push-sell/discount workflow, which is the actual consumer of "what's about to expire," rather
  than added speculatively to this one.

## Schema — `V11__stock_reservation.sql`

```sql
-- ---------------------------------------------------------------- stock_reservation
--
-- A hold against on-hand stock, not a ledger row: mutable, @Version, never forbid_mutation'd.
-- batch_id defaults to the nil uuid for an untracked product, matching stock_balance's own
-- convention (spec §7.3) -- and, unlike the first draft of this migration, carries NO foreign key.
-- A real FK against inventory.batch(id) cannot be satisfied by the nil sentinel -- no such row
-- exists, none is seeded, and stock_balance/stock_movement (V9) both already carry this identical
-- default with no FK for exactly that reason. Proven directly: applying a REFERENCES clause here
-- against V9's schema fails every untracked-product insert with a live 23503. Match the sibling
-- tables, don't diverge from them.
--
-- source_doc_line_id is new versus the first draft. Without it, one reserve() call that FEFO
-- splits across two batches is indistinguishable, at the database, from two different order lines
-- reserved independently -- both are just two rows sharing (source_doc_type, source_doc_id). That
-- makes the natural idempotency key unbuildable (there is no unique index that can tell a legitimate
-- FEFO split from a replayed reserve() call) and makes line-level partial delivery/cancellation
-- unimplementable once sales exists. Proven directly: a partial unique index on the columns without
-- source_doc_line_id fails to build against ordinary FEFO-split data; the identical index WITH it
-- builds clean and correctly refuses a replayed reserve().

CREATE TABLE inventory.stock_reservation
(
    id                 uuid PRIMARY KEY     DEFAULT uuidv7(),
    warehouse_id       uuid          NOT NULL,
    product_id         uuid          NOT NULL,
    batch_id           uuid          NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    quantity           numeric(19, 6) NOT NULL,
    source_doc_type    varchar(50)   NOT NULL,  -- 50, not 40: matches stock_movement/journal_entry
    source_doc_id      uuid          NOT NULL,
    source_doc_line_id uuid          NOT NULL,
    status             varchar(20)   NOT NULL DEFAULT 'ACTIVE',
    expires_at         timestamptz   NOT NULL,

    created_at         timestamptz   NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_at         timestamptz   NOT NULL DEFAULT now(),
    updated_by         uuid,
    version            bigint        NOT NULL DEFAULT 0,

    CONSTRAINT stock_reservation_quantity_positive CHECK (quantity > 0),
    CONSTRAINT stock_reservation_status_valid
        CHECK (status IN ('ACTIVE', 'CONSUMED', 'RELEASED', 'EXPIRED'))
);

-- Refuses a replayed/duplicated reserve() for the same order line + batch while a hold is still
-- open; legitimate re-reservation after a release is unaffected because the old row is no longer
-- ACTIVE. This is the idempotency guard reserve() itself did not have in the first draft.
CREATE UNIQUE INDEX stock_reservation_line_once_idx ON inventory.stock_reservation
    (source_doc_type, source_doc_id, source_doc_line_id, batch_id) WHERE status = 'ACTIVE';

-- Document -> reservations traceability (spec §7.4), now line-aware.
CREATE INDEX stock_reservation_source_doc_idx
    ON inventory.stock_reservation (source_doc_type, source_doc_id, source_doc_line_id);

-- Sweep query. status is the whole predicate, not a key column -- inside a partial index whose
-- predicate already pins status='ACTIVE', a status key column has exactly one possible value, and
-- measured against real data it added ~30% to the index's size for a column Postgres never uses in
-- the resulting plan (Index Cond was on expires_at alone). Dropped from the key versus the naive
-- first draft; spec §7.4 names the pair as what the index serves, not its literal column list.
CREATE INDEX stock_reservation_status_expires_idx
    ON inventory.stock_reservation (expires_at) WHERE status = 'ACTIVE';

-- New versus the first draft: backs the GET .../reservations?warehouseId=&productId=&status=ACTIVE
-- endpoint AND the reservation-vs-balance reconciliation test. Measured against the naive two-index
-- first draft: both queries fell back to scanning every ACTIVE row system-wide and discarding most
-- of them at the heap (a full-table-shaped cost that grows with live order volume, for an endpoint
-- meant to return 50 rows). With this index: an index-only scan, single-digit buffers.
CREATE INDEX stock_reservation_warehouse_active_idx ON inventory.stock_reservation
    (warehouse_id, product_id, created_at DESC) WHERE status = 'ACTIVE';
```

**`V11` also alters the already-shipped `V9__inventory.sql` schema** — the one change to existing
tables this plan makes, and the reason it cannot be "no change to `stock_balance`" as the first
draft claimed:

```sql
-- stock_balance_reserved_not_exceeding_on_hand (V9) is dropped, not adjusted. It was correct only
-- because quantity_reserved was hard-wired to 0; the moment this plan writes to that column it
-- refuses consume() itself (reserved must be decremented before or atomically with the ISSUE that
-- lowers on_hand -- proven live: posting the ISSUE first trips this exact constraint), refuses an
-- ordinary wastage/damage adjustment on any product with an open order, and silently defeats
-- warehouse.allow_negative_stock the instant any reservation exists (GREATEST(on_hand, 0) pins the
-- ceiling to 0 once reserved > 0, proven live on a negative-stock-permitted warehouse). "Reserved
-- can't exceed on-hand" is re-enforced single-layer, in ReservationService.reserve() only -- the
-- identical reasoning V9 already used and documented for the negative-stock check itself.
ALTER TABLE inventory.stock_balance DROP CONSTRAINT stock_balance_reserved_not_exceeding_on_hand;
-- stock_balance_reserved_not_negative (quantity_reserved >= 0) is unaffected and stays.
```

## Aggregates and invariants

| Aggregate | Invariants |
|---|---|
| `Reservation` | `quantity > 0` (aggregate **and** `CHECK`). `expiresAt` strictly after `Instant.now()` at creation (aggregate only — a timezone-slip guard, not enforceable in SQL against a moving `now()`). Every transition only from `ACTIVE`, one-way, terminal — **except** `release()`, which is a no-op (not an error) on both `RELEASED` **and** `EXPIRED`: the post-condition ("no active hold, stock already returned") is already true for both, and a `sales` cancel-order command must be able to call it unconditionally without first checking status. `expire()` has no public HTTP or published-API path — only `ReservationExpirySweeper` calls it. |
| `Batch` (extended) | `expire()`: only from `ACTIVE`. A `BLOCKED` batch is left alone by the sweep. |
| `StockBalance` (touched, not owned here) | `quantity_reserved` only ever moves by exactly the amount a `Reservation` transition moves it. **New aggregate method, `consumeReservation(BigDecimal quantity)`**, replacing the first draft's plan to call `issue()` and a separate reservation-decrement as two steps: it decrements `quantity_reserved` and `quantity_on_hand` together, in the order that keeps every intermediate state (not just the final one) satisfying "reserved ≤ on-hand" — the exact ordering bug the design review caught live. Proved by a reconciliation-style test: sum of every `ACTIVE` reservation's `quantity` for a balance row equals that row's `quantity_reserved`. |

**Cross-aggregate invariant, in the service, with a stated reason:** "does this reservation's batch
have enough uncommitted stock" needs `stock_balance` (a sibling aggregate) and, for FEFO, every
`ACTIVE` batch of the product ordered by `expires_on` — no single aggregate holds enough to answer
alone, so `ReservationServiceImpl` owns it, same shape as plan 10's fiscal-year-overlap reasoning.

**FEFO selection, spelled out (revised):** given `(warehouseId, productId, quantity, expiresAt)` and
no explicit `batchId`, the service loads every `ACTIVE` batch for the product with `expires_on IS
NULL OR expires_on >= expiresAt` (the mechanical shelf-life floor — a batch that would already be
past its date by the time this hold is due is never a candidate), ordered by `expires_on ASC NULLS
LAST, manufactured_on ASC NULLS LAST, id ASC` for selection. **The `manufactured_on` tiebreak is new
— raised directly by the business (2026-09-15):** raw milk is batch-tracked for traceability (which
day's intake a spoilage or a delivery came from) but has no real expiry date — physically, two
days' milk mixes in the same tank, and the batch is a bookkeeping lot, not a claim about which
molecules are which. With `expires_on` blank on every candidate, `expires_on ASC` alone degenerates
to an arbitrary `id` tiebreak; `manufactured_on ASC` first means "oldest received first" — the
actually-intended FIFO behavior for an unexpiring, batch-tracked commodity — before falling back to
`id ASC` only when `manufactured_on` is also tied or blank. It then **re-sorts the chosen candidate
set by `batch_id`** before
acquiring any lock — selection order and lock order are deliberately different, because `expires_on`
is mutable master data and locking in a mutable order is the deadlock the design review found (the
shipped `transfer()` already locks by immutable UUID for the identical reason). For each candidate
in lock order, it locks the `stock_balance` row (`findForUpdate`) and takes
`max(0, min(remaining requested, that row's available))` — the `max(0, …)` guards a negative-stock
warehouse's `available` from ever producing a negative reservation, which would otherwise trip the
`quantity_positive` `CHECK` with an opaque database error instead of a clean refusal — until the
request is covered or candidates run out. If the sum across every candidate is still short, the
whole command fails with `INSUFFICIENT_STOCK` (rich details, see API surface) and nothing is written
— no partial reservation on a failed request (rule 6).

**Multi-line order confirm — stated as a caller obligation, not solved here.** `sales` will confirm
a whole order in one transaction, calling `reserve()` once per line. Two concurrent confirms whose
lines touch the same products in different orders can still deadlock across *separate* `reserve()`
calls even with within-call lock ordering fixed — the design review named this directly. `inventory`
cannot enforce an order across calls it doesn't control; this plan states the obligation explicitly
so `sales`'s plan inherits it deliberately rather than rediscovering it as a production incident:
**a caller issuing multiple `reserve()` calls in one transaction must sort its own lines by
`productId` first**, the same rule spec §14.2 already states for `stock_balance` locking generally.

## API surface

Published, `inventory.api.command`:

```java
public interface ReservationService {
    /** May return more than one row (FEFO can split across batches).
     *  expiresAt must be strictly after now.
     *  @throws DomainException INSUFFICIENT_STOCK — details carry onHand/reserved/available/requested */
    List<StockReservationView> reserve(ReserveStockCommand command);

    /** Posts an ISSUE for exactly this reservation's batch, drawing down reserved stock (does NOT
     *  refuse for lack of on-hand the way an unreserved issue would — the stock is already held).
     *  quantity may be less than the reservation's own quantity: the remainder stays ACTIVE. A full
     *  consume (quantity == reservation quantity, or omitted) transitions to CONSUMED.
     *  @throws DomainException RESERVATION_NOT_FOUND, RESERVATION_NOT_ACTIVE,
     *          RESERVATION_QUANTITY_EXCEEDS_HELD */
    StockMovementView consume(UUID reservationId, ConsumeReservationCommand command);

    /** ACTIVE -> RELEASED, gives quantity_reserved back. A no-op, not an error, if the reservation
     *  is already RELEASED or EXPIRED — a cancel arriving late, or twice, must not fail.
     *  @throws DomainException RESERVATION_NOT_FOUND, RESERVATION_NOT_ACTIVE (CONSUMED only) */
    void release(UUID reservationId);
}

public record ReserveStockCommand(
        UUID warehouseId, UUID productId, UUID batchId /* nullable — null triggers FEFO */,
        BigDecimal quantity, String sourceDocType, UUID sourceDocId, UUID sourceDocLineId,
        Instant expiresAt) {}

public record ConsumeReservationCommand(
        BigDecimal quantity /* nullable — null means "all of it" */,
        String sourceDocType, UUID sourceDocId, Instant occurredAt) {}
```

Published, `inventory.api.query`:

```java
public interface ReservationQuery {
    List<StockReservationView> findBySourceDoc(String sourceDocType, UUID sourceDocId);
    boolean existsActiveForSourceDoc(String sourceDocType, UUID sourceDocId);
    /** Recall support — what's still held against a batch about to be blocked or already expired. */
    List<StockReservationView> findActiveByBatch(UUID batchId);
}
```

`StockAvailabilityQuery` additions:

```java
/** on_hand - reserved, for one balance row. */
BigDecimal available(UUID warehouseId, UUID productId, UUID batchId); // signature unchanged

/** Sum of on_hand - reserved across every ACTIVE batch of a batch-tracked product, OR the single
 *  nil-sentinel balance row for an untracked one. The untracked case is not an afterthought — a
 *  caller filtering only on the tracking flag would silently see zero for every untracked SKU. */
BigDecimal availableAcrossBatches(UUID warehouseId, UUID productId);
```

`StockLedger` (existing published interface) — `PostMovementCommand` gains one field, so an issue
that draws down a reservation is never confused with an unreserved one:

```java
public record PostMovementCommand(
        UUID warehouseId, UUID productId, UUID batchId, MovementType type, BigDecimal quantity,
        String reasonCode, String reasonDetail, String sourceDocType, UUID sourceDocId,
        Instant occurredAt, UUID consumedReservationId /* new, nullable */) {}
```

`StockBalance.issue()` checks `quantity <= on_hand − reserved` (not just `on_hand`) whenever
`consumedReservationId` is null — a walk-in sale or a manual adjustment can no longer silently eat
stock someone else's confirmed order is holding. When `consumedReservationId` is set, the reserved
figure is exactly what this issue is entitled to draw against and is excluded from that check.

HTTP, read-only:

```
GET /api/v1/inventory/reservations?warehouseId=<required>&productId=&status=&cursor=
    -> INVENTORY.READ, WAREHOUSE scope — warehouseId is required, matching every other inventory
       read (the first draft made it optional, which is test 6's exact defect class: an omitted
       scope parameter means there is nothing to check). Keyset-paginated like GET /movements.
```

**No rate limiting on this endpoint — a stated decision, not a silent gap** (raised by the
definition-of-done pass, 2026-09-16). It is authenticated staff-only, every filter is either
scope-checked or indexed (`stock_reservation_warehouse_active_idx`, `…_product_active_idx`), and
the response is a bounded page — the same reasoning `accounting`'s trial-balance endpoint already
gave for the identical call.

`InventoryError` additions:

- `RESERVATION_NOT_FOUND` (404) — no reservation with that id, or outside scope.
- `RESERVATION_NOT_ACTIVE` (409) — `consume` on a `CONSUMED`/`EXPIRED`/`RELEASED` reservation, or
  `release` on `CONSUMED` (not `RELEASED`/`EXPIRED` — see the no-op note above).
- `RESERVATION_QUANTITY_EXCEEDS_HELD` (422) — a partial `consume` requesting more than the
  reservation's own remaining quantity.
- `INSUFFICIENT_STOCK` — reused; **description rewritten**: "There is not enough unreserved stock to
  cover this — either the warehouse genuinely does not have enough on hand, or enough of it is
  already held by other confirmed orders. See `onHand`/`reserved`/`available`/`requested` for the
  breakdown." Every raise site (issue, adjustment, reserve) now populates those four detail keys.

## Open questions

**Both answered by the owner, 2026-09-25 — see `plans/17-adjustment-below-reserved.md`:**
(1) no commercial minimum-shelf-life requirement today; may come later, as its own plan, per
customer or product — nothing built now. (2) **allow** — a loss adjustment may drop on-hand below
what's reserved; the hold is left as is and the shortfall surfaces at delivery. Implemented in
plan 17. The original text below is kept as the record of what was asked.

**Two real ones, both raised directly by the design review, neither decided unilaterally:**

1. **Commercial minimum-shelf-life-on-delivery.** Does any actual customer contract (modern-trade
   retail chains in particular) require a minimum percentage of remaining shelf life at delivery,
   beyond the mechanical "not already expired" floor this plan now enforces? If yes, it needs a
   field on `customer` (a per-customer or per-channel minimum) and a `sales`-side parameter passed
   into `reserve()` — deferred to when `sales`/`customer` are extended together, not guessed at here.
2. **Policy when a non-reservation write (an adjustment, a walk-in issue) would take on-hand below
   what's currently reserved.** This plan's mechanical fix (`StockBalance.issue()` checking against
   `on_hand − reserved` for unreserved writes) turns the first draft's opaque database 500 into a
   clean, named refusal — but *refuse* is one of at least three defensible policies (the others:
   auto-shrink the blocking reservation(s) FEFO-wise to fit, or allow it and let the shortfall
   surface at delivery time instead). Refuse is what this plan implements, as the conservative
   default consistent with how this codebase always chooses to refuse rather than silently
   reallocate stock someone else was promised — **but it is the owner's call, not an architectural
   one**, and switching to a different policy later is a service-layer change only, no schema
   change, if this default turns out to be wrong for how the business actually wants a 6am wastage
   entry to behave when it collides with a confirmed order.

**One mechanical item, not really open, flagged so it isn't lost:** `PostMovementCommand.quantity`
(and `ReserveStockCommand.quantity`) is in the product's base UoM, same as the shipped V9 contract
already assumes with no explicit statement anywhere. `catalog.UomConverter` exists because real
orders arrive in cartons/cases; nothing currently converts at this boundary. Pre-existing gap, not
introduced by this plan, but worth a one-line statement in `sales`'s own plan rather than being
silently inherited a second time.

## Tests

- **Test 4 (concurrency), reservation-specific instance** — two concurrent `reserve()` calls for
  the last unit of one batch: one succeeds, one gets `INSUFFICIENT_STOCK`, `quantity_reserved` never
  exceeds `quantity_on_hand`. A second case: a concurrent `reserve()` and a manual `ADJUSTMENT_OUT`
  on the same balance row serialise on the identical lock, and the adjustment is refused cleanly
  (open question 2's default) rather than hitting a database constraint. *(Superseded by plan 17, 2026-09-26: the
  adjustment is now always recorded; the test forces reserve-first and asserts on-hand 10, held 15.)*
- **Reservation-balance reconciliation** — for a given balance row, sum of every `ACTIVE`
  reservation's `quantity` equals that row's `quantity_reserved`, asserted after a mixed sequence
  of `reserve`/`consume` (full and partial)/`release`/`expire`.
- FEFO picks the earliest-`expires_on` batch first; splits across two batches when the first is
  insufficient; **skips a batch whose `expires_on` is before the reservation's `expires_at`**, even
  if it has stock (the shelf-life-floor case that failed live in the design review); skips
  `BLOCKED`/`EXPIRED` batches; handles a product with no `expires_on` on any batch (sorts last, not
  an error); **for a product where no candidate batch has an `expires_on` at all (raw milk),
  falls back to `manufactured_on ASC` — oldest received first — rather than an arbitrary order.**
- `consume` (full) posts exactly one `ISSUE` carrying the reservation's own batch/quantity and the
  caller's `occurredAt`/`sourceDoc*`, and the reservation reads `CONSUMED`; **`consume` (partial)**
  posts an `ISSUE` for less than the reservation's quantity and leaves it `ACTIVE` with the
  remainder; consuming more than what's held is refused with `RESERVATION_QUANTITY_EXCEEDS_HELD`,
  writing nothing; consuming an already-`CONSUMED`/`RELEASED`/`EXPIRED` reservation is refused, not
  a second movement.
- `release` on `ACTIVE` returns stock to `available` immediately; `release` on `RELEASED` **and**
  on `EXPIRED` is both a no-op, not an error.
- A walk-in `StockLedger.post(ISSUE)` with no `consumedReservationId` against a balance row with
  more reserved than the issue would leave on hand is refused with `INSUFFICIENT_STOCK`, cleanly —
  not a `DataIntegrityViolationException`. The identical shape for a manual `ADJUSTMENT_OUT`.
- `reserve()` called twice with the same `(sourceDocType, sourceDocId, sourceDocLineId)` while the
  first hold is still `ACTIVE` is refused as a duplicate, not a second full reservation — the
  idempotency case the first draft had no guard for at all.
- `ReservationExpirySweeper`: an `ACTIVE` reservation past `expires_at` is `EXPIRED` after the sweep,
  its balance row's `quantity_reserved` drops by exactly its quantity, and one `audit_log` row
  summarises the run; a reservation not yet expired, or a sweep with zero eligible rows, is
  untouched/a no-op.
- `BatchExpirySweeper`: an `ACTIVE` batch past `expires_on` becomes `EXPIRED`; a `BLOCKED` batch past
  its own `expires_on` is left `BLOCKED`; **any `ACTIVE` reservation still pinned to the batch it
  just expired is surfaced by `ReservationQuery.findActiveByBatch`**, not silently stranded; a
  subsequent `consume` against the now-`EXPIRED` batch is refused with `BATCH_NOT_ACTIVE`.
- `reserve()` with `expiresAt` not strictly in the future is refused before anything is written.
- Every `api/command`/`api/query` method gets a raw-SQL-seeded test, per `CLAUDE.md`'s own mandate.
- `GET /inventory/reservations` — `warehouseId` omitted is a 400, not a system-wide list; a
  warehouse outside the caller's scope is empty/404 (test 6's shape); pagination is exercised past
  one page.

## How the human verifies it by hand

`reserve`/`consume`/`release` have no HTTP endpoint — verification is the committed integration
tests plus direct SQL against a seeded local database:

```sql
SELECT id, batch_id, quantity, status, source_doc_line_id, expires_at
FROM inventory.stock_reservation WHERE source_doc_type = 'TEST' ORDER BY created_at;

SELECT warehouse_id, product_id, batch_id, quantity_on_hand, quantity_reserved
FROM inventory.stock_balance WHERE product_id = '<test product>';
```

The one HTTP-reachable piece:

```bash
curl -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/v1/inventory/reservations?warehouseId=$WH&status=ACTIVE"
```

The two sweeps: seed a reservation/batch with an already-past `expires_at`/`expires_on` via raw SQL,
invoke the sweeper bean's method directly (package-private, same-package test — no HTTP surface,
same as `SessionPruner`), then re-run the `SELECT`s above and confirm the status flip, the balance
adjustment, and the new `audit_log` row.

## Design review — findings incorporated

Three agents (`business-scenario-simulator`, `business-rules-auditor`, `database-design-auditor`)
reviewed the first draft on 2026-09-14, before any code existed. Method: two ran empirically — a
throwaway Postgres 18 instance with the draft `V11` DDL applied verbatim, seeded data, and a
scratch harness executing the plan's own prose against the real shipped `inventory` module; one
reasoned from the plan text, the spec, and the shipped code directly. 18 distinct real defects
were found, several independently by more than one agent (the `batch_id` FK against a nonexistent
row was proven live by two agents separately; the `stock_balance` CHECK constraint break by three).
**Every CRITICAL and HIGH finding is fixed above; two policy-level findings are open questions
rather than unilateral decisions; one pre-existing, out-of-scope gap (UoM conversion at this
boundary) is stated rather than fixed here.** No finding was dismissed without a stated reason —
where an agent's proposed fix was itself reconsidered (e.g., seeding a sentinel batch row instead
of dropping the FK), the reason for the alternative chosen is in the schema comments above.

## Implementation notes — two deviations found while building it, neither changing the design's intent

1. **`stock_reservation` gained a `quantity_consumed` column, not in the reviewed DDL above.**
   Modelling a partial `consume()` by mutating `quantity` itself down to zero would have collided
   with `quantity`'s own `CHECK (quantity > 0)` the instant a reservation was fully drawn down.
   `quantity` now stays exactly what the hold was originally for; `quantity_consumed` tracks how
   much of it has been drawn down, and `remaining()` (`quantity − quantity_consumed`) is what
   `stock_balance.quantity_reserved` is owed. A `CHECK (quantity_consumed >= 0 AND quantity_consumed
   <= quantity)` keeps the two in lockstep. The reconciliation test sums `remaining()` across
   `ACTIVE` rows rather than `quantity` itself, which is the more correct thing to sum anyway.
2. **`StockLedger`'s published `PostMovementCommand` was *not* changed, unlike the plan's stated
   design.** The plan proposed a new `consumedReservationId` field on the public contract so an
   issue could be marked "this draws down a reservation." Building it, a smaller change turned out
   sufficient: `StockBalance` gained `consumeReservation(quantity)` — a method distinct from
   `issue(quantity, allowNegative)`, doing the reserved-and-on-hand decrement together as one
   change to one entity (closing the ordering bug the design review found) and never checking the
   reserved floor at all, because by construction it is only ever called by
   `ReservationServiceImpl.consume` for exactly the amount already set aside. `InventoryService`
   exposes a package-private `postReservedIssue(...)` that uses it, called directly by
   `ReservationServiceImpl` (same package) — never through `StockLedger.post`. The published,
   external contract stays exactly as it shipped in plan 09; nothing outside this module ever needs
   to say "this issue is reservation-backed," because the only caller that could construct such an
   issue is this module's own reservation service.

**Final state, full `./mvnw clean verify`: 875 tests, 0 failures, 0 errors** (318 unit, 557
integration — was 839/318/521 before this plan). New: `ReservationPublishedApiIT` (25),
`ReservationSweepIT` (6), plus reservation-specific additions to `InventoryConcurrencyIT` (2) and
`InventoryIsolationIT` (2), and one rewritten `InventoryDatabaseIT` case reflecting the dropped
`stock_balance` constraint.

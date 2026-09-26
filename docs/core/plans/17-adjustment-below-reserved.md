# Plan 17 — a stock adjustment may drop on-hand below what's reserved

Status: **approved 2026-09-26, implemented (`c7741b1`), then a fix round after both audits** —
see "Fix round" at the end. Where the shipped slice differs from the approved text, all recorded
here rather than hidden in the sections below:

1. **`consumeReservation` now checks the negative-stock policy** — found while implementing. A hold
   used to prove the goods were on the shelf; this plan breaks that. Without the check, "deliver 10
   after losing 3" would silently take a deny-negative warehouse to −3 instead of refusing.
2. **Integration test location:** planned as an HTTP `InventoryApiIT` case; shipped at the published
   `ReservationService.consume` level in `ReservationPublishedApiIT` (what a delivery calls). The
   HTTP path through `sales` was verified by the definition-of-done audit.
3. **`InventoryConcurrencyIT.reserveVersusAdjustmentSerialises` rewritten** — not in the approved
   file list; its premise ("the adjustment is refused") is exactly what this plan reverses.
4. **Bundled into the same commit:** the plan 16 hand-check record and parking Phase 6 / VAT in
   BACKLOG (owner's instruction the same day) — unrelated to this slice's code.
5. **Fix round (owner, 2026-09-26):** two further decisions widened the scope — receipt reversals
   and write-offs from EXPIRED/BLOCKED batches. See "Fix round".

## Goal

Close plan 11's two open owner questions with the owner's answers (2026-09-25):

1. **Minimum shelf life on delivery:** not required today; may be in the future. **No code.**
   Recorded as a decision; the current rule (a batch must not expire before the reservation hold
   ends, `reserve()`'s own floor) stays. If a real customer contract needs "at least N days left",
   that becomes a per-customer or per-product setting in its own plan — nothing now.
2. **An adjustment that would drop on-hand below what's reserved:** **allow it.** Today
   `StockBalance.issue()` refuses (`INVENTORY.INSUFFICIENT_STOCK`) — plan 11's default. A physical
   loss (spoilage, damage, theft, a recount) is a fact that has already happened; refusing to record
   it only makes the books lie about what is on the shelf.

## In scope

- `ADJUSTMENT_OUT` movements (any reason: WASTAGE, DAMAGE, PROCESS_LOSS, EXPIRY, THEFT, RECOUNT,
  OTHER) skip the reserved floor.
- The warehouse's negative-stock policy still applies: an adjustment may go below *reserved*, but
  not below *zero* unless the warehouse allows negative stock. Same rule as before for "below zero".
- Reservations are **left as they are** — not shrunk, not released. On-hand may then be below
  reserved; `available` (on-hand − reserved) goes negative, so no new order can reserve that stock.

## Out of scope

- **Transfers out and ledger `ISSUE`s keep the floor.** Only a recorded loss may eat into
  reserved stock; moving reserved stock to another warehouse or issuing it unreserved would still be
  taking a confirmed order's goods, so those stay refused. *(Fix round: a goods-receipt reversal is now
  exempt too, via `StockLedger.reverseReceipt` — it removes stock that never existed.)*
- Auto-shrinking or releasing reservations (the other option in plan 11 Q2 — not chosen).
- Warning or notifying anyone that an order is now over-reserved. The order finds out at delivery
  (see below). A report or alert is a later, separate piece.
- Any schema change — the only database check that would block this
  (`stock_balance_reserved_not_exceeding_on_hand`) was already dropped in V11.

## What happens to the order afterwards

Example: 10 on hand, 10 reserved for SO-1, 3 spoiled → adjustment out 3 → on hand 7, reserved 10,
available −3. SO-1's delivery of 10 then consumes its reservation: with negative stock denied, it
fails with `INVENTORY.INSUFFICIENT_STOCK` (the goods genuinely aren't there); a delivery of 7
succeeds. With negative stock allowed, the delivery of 10 goes through and on-hand goes to −3,
exactly as it would for any other issue in that warehouse.

## Files

- `inventory/internal/domain/StockBalance.java` — `issue()` gains the rule: the reserved floor
  applies unless the movement is a loss adjustment. Likely a separate method (`adjustOut`) rather
  than a boolean flag, so a caller cannot opt out by accident. Javadoc updated (it currently
  documents plan 11's refuse default).
- `inventory/internal/service/InventoryService.java` — `applyMovement` routes `ADJUSTMENT_OUT` to
  the new method; `postReservedIssue` passes the warehouse's negative-stock policy to
  `consumeReservation`.
- `StockBalance.consumeReservation` — now refuses to go below zero in a deny-negative warehouse
  (added during implementation, see Status).
- `inventory` tests — see below.
- `docs/core/PROGRESS.md` — both decisions in the decision log; "Blocked on" row cleared.
- `docs/core/plans/11-stock-reservation.md` — open questions 1 and 2 marked answered.
- `docs/core/BACKLOG.md` — Phase 6 (Manufacturing) and VAT moved here (owner, 2026-09-26: skip
  both for now, get V1 into the frontend's hands first).

## Tests

- Unit (`InventoryRulesTest`): reserved 10, on hand 10, adjust out 3 → on hand 7, reserved 10;
  adjust out below zero with negative denied → still refused; transfer-out below reserved → still
  refused.
- Integration — shipped in `ReservationPublishedApiIT.lossBelowReservedIsRecordedAndTheHoldFindsOutAtConsume`
  (at the published `ReservationService.consume` a delivery calls, not through `sales` HTTP): an
  active hold of 10, a WASTAGE of 3 → on hand 7, reserved 10, reservation still ACTIVE; consuming
  10 → `INSUFFICIENT_STOCK`; consuming 7 → succeeds, on hand 0.
- `InventoryConcurrencyIT.reserveVersusAdjustmentSerialises` rewritten: its old premise ("the
  adjustment is refused") is exactly what this plan reverses. It now asserts the loss always lands
  exactly once and the reservation is either the full hold or nothing — no lost update.
- Mutation checks, both run: (a) route `ADJUSTMENT_OUT` back through `issue()` → the integration
  test fails; (b) remove the new `consumeReservation` guard → the integration test fails.
- Touches none of the nine required tests' guarantees (Test 2 reconciliation still holds —
  the adjustment is a normal ledger movement).

## How the human verifies it by hand

```bash
# Seed: product with 10 on hand; confirm a sales order for 10 (reserves all 10).
curl -X POST .../inventory/adjustments -H "Idempotency-Key: $(uuidgen)" -d \
  '{"warehouseId":"'$WH'","productId":"'$MILK'","quantity":-3,"unitCost":0,
    "reasonCode":"WASTAGE","occurredAt":"<now>"}'
# -> 201 (was 409 INSUFFICIENT_STOCK before this plan)
psql -c "select quantity_on_hand, quantity_reserved from inventory.stock_balance where product_id='$MILK'"
# -> 7, 10
# Deliver 10 against the order -> 409 INSUFFICIENT_STOCK; deliver 7 -> 201
```

## Open questions

- None.

## Fix round (2026-09-26) — after `module-auditor` and `definition-of-done-auditor`

Both audits: the core change is correct, no critical or high findings; a mid-delivery
`INSUFFICIENT_STOCK` rolls the whole delivery back cleanly; both reconciliations hold. Fixed:

- **Aggregate availability undercounted (real bug, both audits).** `availableAcrossBatches` and
  `availableAcrossBatchesNotExpiringBefore` summed raw `on_hand − reserved` per batch, so one batch
  below its hold went negative and hid stock on other batches that `reserve()` (which clamps each
  batch at zero) could still hand out. After a delivery reversal, `reReserveGivenBackCapacity`
  re-held too little. Now `SUM(GREATEST(on_hand − reserved, 0))`; `reserve()`'s shortfall details
  report what could actually be covered. Single-row `available()` stays honestly negative.
- **Receipt reversal below reserved — owner decision: allow.** 10 held, 3 lost (7), a mistaken GRN
  of 5 (12): reversing that GRN used to be refused, leaving 5 phantom units. New published
  `StockLedger.reverseReceipt` (used by `GoodsReceiptService`): skips the reserved floor and the
  batch's issuable status, keeps the negative-stock policy. `StockLedger.post` is unchanged — any
  other issue keeps the floor. `StockBalance.adjustOut` renamed `issueBelowReserved`, since it now
  serves both a loss and a reversal.
- **Write-off from an EXPIRED or BLOCKED batch — owner decision: allow any reason.** Adjustments no
  longer check the batch's issuable status (expired stock is the most common dairy loss, and it
  could not be recorded at all). Transfers out and sales still refuse those batches.
  `InventoryApiIT`'s two batch-status tests now assert that on a transfer.
- **Tests added or made real:** two-batch aggregate availability (raw SQL seed); consume after a
  loss in an allow-negative warehouse (→ −3); write-off from EXPIRED and BLOCKED batches;
  receipt reversal below reserved vs. an ordinary ledger ISSUE still refused (raw SQL seed); a
  loss-below-reserved step in `reconciliationHoldsAfterAMixedSequence`, now also asserting Test 2
  (ledger replay = on-hand); `reserveVersusAdjustmentSerialises` made deterministic with a
  blocker connection, reserve forced first — the old latch version stayed green with plan 17
  reverted (6/6 runs, module-auditor).
- **Mutation-checked, each reverted on its own, each turned its test red:** the clamp; the
  reversal's floor bypass; the write-off's batch-status bypass; routing a loss back through
  `issue()` (now caught by the concurrency test too); the allow-negative consume path.
- **Stale text corrected:** the spec's `StockBalance` invariant and §14.2 row (amended, recorded as
  a deviation); `ReservationService.consume` javadoc and `@throws`; `postReservedIssue`;
  `StockAvailabilityQuery`; `ReservationServiceImpl`'s class javadoc; `StockBalance.issue`/
  `addReservation`; `InventoryDatabaseIT`; the `INSUFFICIENT_STOCK` description (catalog regenerated);
  plan 11's Tests section.

**Behaviour to know, not a defect:** when several orders hold stock on a row that suffered a loss,
whichever delivers first gets its full hold and the later one absorbs the whole shortfall. A hold
that outlives a loss also claims the next receipt first. Both follow from "reservations are left
untouched".

**Left in BACKLOG:** an alert or report when on-hand drops below reserved (today the order finds
out at delivery); `INSUFFICIENT_STOCK` details carry no productId/batchId, so a multi-line delivery
can't tell which line was short.

**Definition-of-done re-run (2026-09-26): GO.** Closed its remaining gaps: a test for a receipt
reversal from an EXPIRED batch, and an ArchUnit rule so only `purchasing` may call
`StockLedger.reverseReceipt`. By design, not a defect: a manual adjustment out (any reason) can
remove reserved or blocked-batch stock with only the adjust permission — the owner's decision,
and every adjustment is audit-logged. **Plan 17: done, with recorded gaps (BACKLOG `inventory`).**

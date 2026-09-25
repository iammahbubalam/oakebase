# Plan 17 — a stock adjustment may drop on-hand below what's reserved

Status: **approved 2026-09-26, implemented.** One change from the text below, found while
implementing: `StockBalance.consumeReservation` never checked the negative-stock policy, because a
hold used to prove the goods were on the shelf. This plan breaks that, so it now checks — without
it, the "deliver 10 after losing 3" example would have silently taken a deny-negative warehouse to
−3 instead of refusing. See "What happens to the order afterwards".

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
  taking a confirmed order's goods, so those stay refused.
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

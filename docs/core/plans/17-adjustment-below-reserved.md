# Plan 17 — a stock adjustment may drop on-hand below what's reserved

Status: **awaiting approval.**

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
  the new method; everything else unchanged.
- `inventory` tests — see below.
- `docs/core/PROGRESS.md` — both decisions in the decision log; "Blocked on" row cleared.
- `docs/core/plans/11-stock-reservation.md` — open questions 1 and 2 marked answered.

## Tests

- Unit (`InventoryRulesTest`): reserved 10, on hand 10, adjust out 3 → on hand 7, reserved 10;
  adjust out below zero with negative denied → still refused; transfer-out below reserved → still
  refused.
- Integration (`InventoryApiIT`), seeded with raw SQL: an active reservation, then
  `POST /api/v1/inventory/adjustments` WASTAGE below reserved → 201, balance shows on hand < reserved,
  reservation untouched; then a delivery of the full reserved quantity → 409 `INSUFFICIENT_STOCK`,
  a delivery of what's left → succeeds.
- Mutation check: put the old floor back on `ADJUSTMENT_OUT` → the integration test fails.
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

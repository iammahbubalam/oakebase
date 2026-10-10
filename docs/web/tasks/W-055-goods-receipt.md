
- **Slice C: reversal checks the receipt's own warehouse.**

## Completion notes (plan D1, 2026-10-10)
Built per plan D1. **Receive goods**: from the order page (primary button once approved) or from the Goods receipts list (picker of orders still waiting) → `/purchasing/receipts/new?purchaseOrderId=`: warehouse (only those the user may receive at; preselected when one), arrived-on, memo, one row per open line pre-filled with exactly what is still open at the order's cost, batch number / manufactured / expiry for batch-tracked products only, "Receive everything open" / "Clear quantities", exact live total, a row cannot take more than what is open (`OVER_RECEIPT` is also shown if the backend refuses). Reversal now asks for its business date. Tests: open-line maths, schema (over-receipt per row, at least one row, request body, batch fields only for tracked products), form component (8), e2e: partial receive → *Partially received* → rest from the list → *Received* → nothing waiting.

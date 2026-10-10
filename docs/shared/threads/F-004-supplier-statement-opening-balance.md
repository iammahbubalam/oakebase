# F-004 — Supplier statement has no opening balance, so a date-filtered running balance is wrong

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | OPEN |
| Opened | 2026-10-10 |
| Blocks | W-059 acceptance "running balance matches the backend's" |

## What

`GET /api/v1/suppliers/{supplierId}/statement?from&to` returns rows (`amount`, `amountOutstanding` on
purchase rows only) and no balance. The web app computes a running balance by summing the rows it
received, starting from 0. With a `from` date that is later than the supplier's first document, the
true balance at `from` (everything before it) is missing, so every running balance shown is off by that
amount. Without a date filter it is right.

## Evidence

- `core/.../accounting/api/view/SupplierStatementLine.java` — no balance fields.
- `web/src/features/purchasing/statement/components/statement-table.tsx` `computeRowsWithBalance` starts `running = 0n`.

## Smallest change asked for

Either an `openingBalance` (as of `from`) on the response — needs a wrapper object instead of a bare array
— or a `runningBalance` per row computed by the ledger. Same shape wanted later for the customer statement (W-069).

## Until then

The statement page shows the running balance only when no `from` date is set, and labels it
"balance within this period" otherwise.

## Log

- 2026-10-10 · frontend · OPEN — found in the 2026-10-10 frontend audit (`docs/web/audit-2026-10-10.md`).

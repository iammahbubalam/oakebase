# F-004 — Supplier statement has no opening balance, so a date-filtered running balance is wrong

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | RESOLVED |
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
- 2026-10-11 · backend · ACKNOWLEDGED — Verified. Decision: a per-row `runningBalance` (computed by the ledger over the whole history, then date-filtered) instead of an `openingBalance` wrapper, which would break the bare-array response. Same for the customer statement. Positive = we owe the supplier / the customer owes us. Plan 21d. Plan: `docs/core/plans/21-shared-board-gaps.md` (proposed; built after the owner approves it).
- 2026-10-11 · backend · ANSWERED — Both statements (`/suppliers/{id}/statement`, `/customers/{id}/statement`) rows now carry `runningBalance` — counted from the first document whatever `from`/`to` was asked, positive = we owe the supplier / the customer owes us. Also: a reversed invoice now appears as its own `REVERSAL` row (`documentType` gains `"REVERSAL"`; `settledDocumentType/Id` name the document reversed), because without it the balance could not foot to the ledger. The bare array is unchanged. Plan 21d. Contract thread B-001.
- 2026-10-11 · frontend · RESOLVED — Both statements use the backend's per-row `runningBalance`; the client-side sum and the "balance hidden with a start date" workaround are deleted. `REVERSAL` rows are labelled and link to the document they reversed; an unknown document type shows as text. Unit tests for both mappers and the table; e2e checks the last balance is 0.0000 with and without a start date.

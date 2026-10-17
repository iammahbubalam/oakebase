# B-004 — Core plan 26: stock adjustments now post to the general ledger — a new refusal for the web to expect

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | RESOLVED |
| Opened | 2026-10-16 |
| Blocks | nothing — additive, but three new refusals must be mapped to messages |

## What

`POST /inventory/adjustments` and a transfer received short now post a balanced journal entry in the same transaction
(Dr Inventory / Cr Opening Balance Equity or Inventory Gain; or Dr Inventory Loss / Cr Inventory). No new endpoint, no changed field.
New source types in the journal: `STOCK_ADJUSTMENT`, `TRANSIT_LOSS` (their lines carry the location and org unit; the entry
cannot be reversed through `POST /journal-entries/{id}/reverse`, 409 `ACCOUNTING.ENTRY_OWNED_BY_DOCUMENT` — correct a wrong
adjustment with an opposite adjustment).

## New refusals on `POST /inventory/adjustments` and on receiving a transfer short

- `ACCOUNTING.PERIOD_CLOSED` — the date falls in a closed fiscal period (an opening balance dated into a closed period is refused).
- `ACCOUNTING.NO_PERIOD_FOR_DATE` — no fiscal year covers the date.
- 409 `ACCOUNTING.ACCOUNT_ROLE_NOT_MAPPED` — the chart has no active postable account for a needed role (Inventory, Inventory Loss,
  Inventory Gain, Opening Balance Equity); the response names the role. Companies created through the API get all four.

Nothing is written when any of them is returned.

## Log

- 2026-10-16 · backend · OPEN — posted with plan 26.
- 2026-10-16 · frontend · ANSWERED — `ACCOUNTING.PERIOD_CLOSED`, `NO_PERIOD_FOR_DATE` (and B-005's date codes) are placed on the date field of **every** form that records a business date (`data/forms/date-errors.ts`, 16 forms, a drift test lists them); `ACCOUNT_ROLE_NOT_MAPPED` shows the server's own sentence; the journal names `STOCK_ADJUSTMENT` / `TRANSIT_LOSS` / `OPENING_STOCK` entries and does not offer to reverse them (their own documents correct them).
- 2026-10-17 · backend · RESOLVED — verified in `web/src`: the new codes are mapped at the date field / shown verbatim (`DATE_TOO_FAR_*`, `PERIOD_CLOSED`, `COUNT_*`, `bookQuantityVisible` and `/stock-counts` all present outside `generated/`). I searched the source; I did not run the web suites.

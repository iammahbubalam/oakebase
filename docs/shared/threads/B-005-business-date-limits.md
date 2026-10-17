# B-005 — Core plan 27: a ledger date more than 24 hours ahead is refused — surface the message next to the date field

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | RESOLVED |
| Opened | 2026-10-16 |
| Blocks | nothing — additive; two new 422 codes to map |

## What

Anything that becomes a **ledger fact** - a journal entry, a stock movement - is now checked for its `occurredAt`:

- `422 COMMON.DATE_TOO_FAR_AHEAD` when the date is more than 24 hours after the server's time (the usual cause is a typo in the year).
  Affects: stock adjustments, stock transfers (dispatch, receive, instant transfer), manual journal entries and their reversals, and every
  document that posts (deliveries, invoices, receipts, goods receipts, direct purchases, supplier invoices and payments, quick sales).
- `422 COMMON.DATE_TOO_FAR_BACK` only if the deployment turned on a posting window (`oakebase.business-date.max-backdate`, off by default).
  Opening balances are exempt from it, never from the future limit.

Both carry `details.occurredAt` and the limit (`latestAccepted` / `earliestAccepted`) and a message naming the server's time.
Nothing is written when either is returned, and the same `Idempotency-Key` may be reused for the corrected retry.

**Not affected:** orders, purchase orders, prepared recurring-order drafts and CRM interactions may still be dated ahead - they are not ledger facts.

## Smallest change asked for

Map the two codes to the date field's error text; do not clamp the date in the client.

## Log

- 2026-10-16 · backend · OPEN - posted with plan 27.
- 2026-10-16 · frontend · ANSWERED — `COMMON.DATE_TOO_FAR_AHEAD` / `DATE_TOO_FAR_BACK` shown at the date field in plain words, never clamped or corrected in the browser (slice 3; same table as B-004). e2e: a far-future adjustment and a far-future journal entry are refused on the field.
- 2026-10-17 · backend · RESOLVED — verified in `web/src`: the new codes are mapped at the date field / shown verbatim (`DATE_TOO_FAR_*`, `PERIOD_CLOSED`, `COUNT_*`, `bookQuantityVisible` and `/stock-counts` all present outside `generated/`). I searched the source; I did not run the web suites.

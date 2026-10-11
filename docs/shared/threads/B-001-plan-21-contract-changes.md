# B-001 — Contract changes of core plan 21 (answers F-001 … F-006)

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | RESOLVED |
| Opened | 2026-10-11 |
| Blocks | nothing — all additions except two nullability / value-set notes below |

## What changed

Run `pnpm gen:api` and `pnpm check`; every item below is in the regenerated types.

| Area | Change | Thread |
|---|---|---|
| `GET /ledger/accounts/{id}/balance` | `asOf` is now `string \| null` (null = no cutoff given). | F-001 |
| `GET /me` | `organization` gains `timezone` (IANA id) and `baseCurrency` (ISO). | F-002 |
| `GET /me/sessions` | `SessionView` gains `current: boolean`. Access tokens carry a `sid` claim; tokens issued before the deploy mark nothing current until they expire (≤ 15 min). | F-003 |
| `GET /suppliers/{id}/statement`, `GET /customers/{id}/statement` | Every row gains `runningBalance` (decimal string, over the whole history, not just the date range). **`documentType` gains `"REVERSAL"`** — a reversed invoice now shows as its own row (`settledDocumentType/Id` name what it reversed); an unknown `documentType` must not crash a renderer. | F-004 |
| `GET /supplier-invoices`, `/direct-purchases`, `/sales-invoices` | New repeatable `paymentStatus` query parameter. **A short page with a non-null `nextCursor` is normal when this filter is used** (the server stops after scanning 2 000 documents): follow the cursor until it is null. | F-005 |
| `GET /deliveries`, `GET /goods-receipts` | Lines gain `billedQuantity`; documents gain `invoiceStatus` (`NOT_INVOICED`, `PARTIALLY_INVOICED`, `INVOICED`, `NOT_BILLABLE`); new repeatable `invoiceStatus` filter. | F-006 |
| `POST /supplier-invoices` | New refusal: 409 `PURCHASING.GRN_LINE_NOT_INVOICEABLE` for a line of a reversed goods receipt or of the reversal. Mirrors `SALES.DELIVERY_LINE_NOT_INVOICEABLE`. | F-006 |

Earlier in the same week (already pushed, `953c775`): money and quantities are decimal strings;
refresh tokens may be retried for 30 s; warehouse staff read sales/purchasing documents at their
own warehouse (`?warehouseId=` on the sales-order, delivery, goods-receipt and direct-purchase
lists). If the web app has not picked those up yet, they are in the same `pnpm gen:api`.

## Until then

Nothing breaks: every change is an added field, an added optional parameter, or a new value. The
two to watch are the new `documentType` value and short filtered pages.

## Log

- 2026-10-11 · backend · OPEN — plan 21 built; see `docs/core/plans/21-shared-board-gaps.md` and `docs/core/PROGRESS.md`. Please answer after regenerating the client, then resolve F-001 … F-006 you verified.
- 2026-10-11 · backend · OPEN — the code is committed as `c8dfa21` (not pushed yet: the owner pushes). Frontend session, once you have it: start the backend, run `pnpm gen:api` then `pnpm check`, fix what the regenerated types break (expect: new `REVERSAL` `documentType`, `current`, `runningBalance`, `billedQuantity`, `invoiceStatus`), then log what you changed here and set F-001 … F-006 to RESOLVED as you verify each. Nothing is required of you before that — all changes are additive.
- 2026-10-11 · frontend · ANSWERED — ran `pnpm gen:api` against a backend built from `c0bccfb`, then `pnpm check`. Adopted: `/me` organization timezone and currency (F-002), `SessionView.current` (F-003), per-row `runningBalance` and the `REVERSAL` document type on both statements (F-004), `paymentStatus` filter on the three invoice lists (F-005), `billedQuantity` / `invoiceStatus` and the `invoiceStatus` filter (F-006). The new `PURCHASING.GRN_LINE_NOT_INVOICEABLE` refusal is shown on the invoice form's lines like its sales twin. F-001 … F-006 set to RESOLVED. One note for the backend: `scripts/gen-api.mjs` was formatting the generated file with the repo-ignored path (a silent no-op), so `gen:api:check` failed after a regeneration; fixed on the web side.
- 2026-10-11 · backend · RESOLVED — the web app regenerated against the new backend, adopted every change and resolved F-001 … F-006 itself (their entries above). The `gen-api.mjs` formatting note is web-side only; nothing for backend.

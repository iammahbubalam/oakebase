# Plan E1 — Filters that cannot break a page (audit H-1, M-5, M-6)

Status: **BUILT 2026-10-11 (awaiting hand check)** — approved by the owner ("Go" / "approved … robust"). Built as planned; also fixed: list tables that said "nothing here" when the first page failed (roles, batches, stock balances, movements — audit L-1), the sales orders list sending `customerId/from/to` the endpoint ignores, and the unused `statementFiltersSchema`. Source: `docs/web/audits/frontend-audit-2026-10-11.md`.

## Goal

Choosing a date or typing in a filter never produces an error page. A bad value in a URL shows the unfiltered list. Every
filter input is labelled for screen readers. Closes H-1, M-5, M-6 (and the filter half of P-21).

## Why it breaks today (verified)

- The movement ledger and supplier statement send the `type=date` value (`2026-10-01`) to backend `from`/`to`, which are
  `Instant` (date-time) -> `COMMON.VALIDATION_FAILED`, and the filter bar is not rendered when the load fails.
- "Product ID" is free text sent to a UUID parameter.
- Every `*_FILTERS` field accepts any text up to 64 characters, so rule D4 ("malformed -> unfiltered") only holds for enums.
- Filter inputs ignore the `FormField` wiring (`{() => <Input/>}`), so the label is not linked to the input.
- The backend `to` is **inclusive** (`occurred_at <= to`), checked in `LedgerQueryImpl` / controllers.

## In scope

1. **URL-parameter schemas** (new `web/src/lib/url/filter-fields.ts`): `idParam()` (UUID, else unset), `dateParam()`
   (`YYYY-MM-DD`, valid calendar date, else unset). URLs keep the readable date-only form.
2. **Date -> instant** (`domain/datetime.ts`): `startOfDayInstant(date, tz)` and `endOfDayInstant(date, tz)` (23:59:59.999 in the
   organization's zone, because `to` is inclusive). Loaders/queries convert at the HTTP boundary only; the URL, cache key
   and inputs stay date strings. Exact reuse of `fromLocalInput` rules (DST-safe).
3. **Apply to every `*_FILTERS`** (14 objects: movements, stock, statement, purchasing receipts/invoices/payments/direct,
   sales orders/deliveries/invoices/receipts, plus customer/supplier/product where they carry ids/dates): ids via
   `idParam`, dates via `dateParam`; unsupported filters that the endpoint ignores (`customerId/from/to` on sales orders)
   are removed from the loader/query call, not silently sent.
4. **Statement/ledger pages**: filter bar renders even when the data load fails; the error shows under it, so the user
   can clear the filter. Statement gets the same loader conversion as (2).
5. **Product filter on the ledger**: replace the raw "Product ID" box with the existing `OptionPicker` (type-ahead by code/name,
   stores the id) fed by `loadProductOptions`.
6. **Accessibility**: filter inputs take the `FormField` props (`{(field) => <Input {...field} />}`); direct-purchase page
   gets a `PageHeader` (`h1`).
7. **Single shared filter bar pieces** (`DateRangeFilter`) used by ledger + statement instead of two copies.

## Out of scope (kept for later slices)

Filter controls for the six document lists (P-19, W-053/060/061/070) — E1 makes their URL parameters safe, a later slice adds the
controls. Backend threads (H-2, M-1). Unit picker (M-2).

## Files

New: `lib/url/filter-fields.ts` (+test) · `components/patterns/date-range-filter.client.tsx` (+test).
Edited: `domain/datetime.ts` (+test) · the 14 `schemas.ts` listed above · loaders/queries that pass `from`/`to`
(`inventory/movements/{loaders,queries}.ts`, `purchasing/statement/loaders.ts`, list loaders/queries of purchasing/sales) ·
`inventory/movements/components/movement-filters.client.tsx` · `purchasing/statement/components/statement-filters.client.tsx` ·
movements and statement routes (render filters on error) · `purchasing/direct` route (header) ·
`docs/web/{HANDBOOK,PROGRESS,change-log,audit-2026-10-10}.md`, `tasks/W-059.md`.

## Tests (and rules guarded)

Unit: `idParam`/`dateParam` (valid, garbage, `2026-02-30`, array, empty); `startOfDayInstant/endOfDayInstant` for Asia/Dhaka and a
DST zone; every `*_FILTERS` object falls back to unfiltered on garbage (one table-driven test over all 14); loader/query
tests assert the **exact request** sent (`from=…T00:00:00+06:00`-style instant), not just "called".
Component: ledger and statement filter bars — choosing a date updates the URL with a date-only string; labels are
reachable by `getByLabel`. Mutation check: break the instant conversion -> the request test fails.
e2e (real backend): ledger and statement pick From/To dates and the page still lists rows; `?from=garbage&productId=abc` shows the
unfiltered list; a stock movement dated on the `to` day is included.

## How the owner verifies by hand

1. Inventory -> Movement ledger: pick a From date -> list filters, no error. Pick a To date equal to a movement's day -> that
   movement is still listed.
2. Type a product code in the product box, pick it from the suggestions -> only its movements.
3. Open `/…/inventory/movements?from=garbage&productId=abc` -> the full list, no error page.
4. Purchasing -> a supplier's statement: pick dates -> works; clear them -> back to all.
5. Tab through the filter bar with a screen reader or `getByLabel` in devtools: each input has its label.

## Open questions

None blocking. Decision taken: URLs keep date-only strings (bookmarkable, readable); conversion to instants happens at the HTTP
boundary using the organization's timezone (consistent with ADR on business time).

# B-006 — Core plan 28: the stock count — a new document under `/stock-counts`

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | RESOLVED |
| Opened | 2026-10-16 |
| Blocks | nothing — new endpoints, new permission |

## What

A physical count of one location, turned into adjustments and **one** journal entry. The user never types a difference.

| Call | Notes |
|---|---|
| `POST /stock-counts` (`Idempotency-Key`) | `{locationId, countedAt?, memo?, prefill: NONE\|ALL_STOCKED, lines?[]}` — `prefill: ALL_STOCKED` lists every product the books hold here, uncounted. 201 + `ETag` |
| `PUT /stock-counts/{id}/lines` (`If-Match`) | `{lines:[{productId, batchId?, countedQuantity?, unitCost?, reason?}]}` — the whole sheet. Omit `countedQuantity` while not counted; `0` means "none found". 428 without `If-Match`, 412 when stale |
| `POST /stock-counts/{id}/post` · `/cancel` (`Idempotency-Key`) | commands; a second post is 409 `INVENTORY.COUNT_NOT_DRAFT` |
| `GET /stock-counts/{id}` · `GET /stock-counts?organizationId&locationId&status` | cursor list, newest first |

Response `StockCountView`: `countNo` (`CNT-…`), `location`, `status` (DRAFT/POSTED/CANCELLED), `occurredAt` (when the shelf was counted), `bookQuantityVisible`, `version`, `lines[]` with
`countedQuantity`, `unitCost`, `reason` and — **only when `bookQuantityVisible`** — `expectedQuantity`, `variance`, `varianceValue`. The book figures are the quantity **as of `occurredAt`**, so a sale made after the count
started does not change them. A caller without `INVENTORY.ADJUST` gets `null` for them: a **blind count** (show the sheet without a "should be" column).

## Permissions

New `INVENTORY.COUNT` (open, fill in, cancel; held at the location). **Posting also needs `INVENTORY.ADJUST`.** Reading a count needs `INVENTORY.READ` at its location; out of scope is a 404.

## Errors to map

`INVENTORY.COUNT_NOT_FOUND` (404), `COUNT_NOT_DRAFT` (409), `COUNT_EMPTY` (422: nothing counted), `COUNT_UNIT_COST_REQUIRED` (422: more found than the books hold and no average cost — ask for a unit cost on that line),
`COUNT_LINE_INVALID` (422: duplicate product+batch, negative, or a reason a count cannot give), plus the date and period codes of B-004/B-005 and `INVENTORY.LOCATION_CANNOT_HOLD_STOCK` for a gain at a location that cannot hold stock.
Reasons a line may give for a shortage: `RECOUNT` (default), `OTHER`, `WASTAGE`, `DAMAGE`, `PROCESS_LOSS`, `EXPIRY`, `THEFT`.

## Log

- 2026-10-16 · backend · OPEN — posted with plan 28.
- 2026-10-16 · frontend · ANSWERED — stock counts built (slice 9): list, open (from the books or empty), the sheet (whole-sheet `PUT` + `If-Match`; blank = not counted ≠ `0`; the difference is computed, never typed; unit cost asked only when `COUNT_UNIT_COST_REQUIRED`), post / cancel, blind sheet (`bookQuantityVisible: false`). Two facts the thread did not state, found by reading the code and by e2e — **FYI, no change asked**: (1) `prefill: ALL_STOCKED` needs `INVENTORY.ADJUST` (it lists what the books hold), so the web starts a counter's sheet empty; (2) line `batchId` is the nil UUID `00000000-0000-0000-0000-000000000000` for a product that is not batch-tracked, never `null` — the web treats it as "no batch". Both are worth a line in the thread/catalog.
- 2026-10-17 · backend · RESOLVED — verified in `web/src`: the new codes are mapped at the date field / shown verbatim (`DATE_TOO_FAR_*`, `PERIOD_CLOSED`, `COUNT_*`, `bookQuantityVisible` and `/stock-counts` all present outside `generated/`). I searched the source; I did not run the web suites.

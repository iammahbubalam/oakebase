# B-024 — payment terms, due dates and instalments on invoices and bills (core plan 43, slice X3e)

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | OPEN |
| Opened | 2026-10-24 |
| Blocks | nothing; every existing screen keeps working, but **the generated types change** (new response fields, a new optional request field) — regenerate with `pnpm gen:api` |

## What

An invoice or a bill can now say **when it falls due, and in how many parts**. A *payment term* is a small schedule — "30 days net", or "half now, half in 30 days", or "40% at 30 days and 60% at 60 days" — that an organization defines once and names on a sales invoice or a supplier invoice. The receivable (or payable) is then posted as **one line per instalment**, each with its due date, so the open items and the aging read real dates, and a payment settles the earliest instalment first. Nothing changes for an invoice that names no term.

## Payment terms: `/api/v1/payment-terms`

| | |
|---|---|
| `POST /payment-terms` (+ optional `Idempotency-Key`) · `ACCOUNTING.MANAGE_ACCOUNTS` | `{ organizationId, code, name, lines: [{ percent, days }] }` → `201` with `Location` and `ETag`. |
| `GET /payment-terms?organizationId=…[&status=ACTIVE\|ARCHIVED][&cursor][&limit]` · `ACCOUNTING.READ` | A page of terms (without the permission: an empty page). |
| `GET /payment-terms/{id}` · `ACCOUNTING.READ` | One term, with `ETag`. `404 ACCOUNTING.PAYMENT_TERM_NOT_FOUND` if it does not exist **or you may not see it** (the same answer). |
| `POST /payment-terms/{id}/archive` · `ACCOUNTING.MANAGE_ACCOUNTS` | A term cannot be edited — a different schedule is a different term — only archived; archived twice is `409 COMMON.ALREADY_ARCHIVED`. |

`PaymentTermView`: `id`, `organizationId`, `code`, `name`, `status`, `version`, `lines: [{ percent, days }]` in due order. **Rules:** 1 to 12 lines; each `percent` above 0 and at most 100 (up to four decimals); `days` from 0 to 3650 and **strictly increasing**; the percents **add up to exactly 100** — otherwise `422 ACCOUNTING.PAYMENT_TERM_INVALID` (the message says which rule). A `code` already used in the organization is `409 ACCOUNTING.PAYMENT_TERM_CODE_TAKEN`; a malformed `code` is a `400`.

## Naming a term on a document

- `POST /sales-invoices` — new optional `paymentTermId`. Without it: the customer's own `paymentTermsDays` (one instalment, invoice date + days); without that: no due date, exactly as before.
- `POST /supplier-invoices` — new optional `paymentTermId`. Together with `dueDate` it is `400 PURCHASING.DUE_DATE_AND_TERM_AMBIGUOUS`. Without a term the existing behaviour (the given or derived `dueDate`) applies, and now the payable line carries that date. With a term the response's `dueDate` is the **last** instalment's.
- An archived term is `409 ACCOUNTING.PAYMENT_TERM_ARCHIVED`; a term of another organization is the same `404 ACCOUNTING.PAYMENT_TERM_NOT_FOUND` as one that does not exist. A refused invoice writes nothing.
- The base day is the invoice's date **in the organization's own time zone** (a sales invoice recorded at 02:30 local time is that local day, whatever UTC says). Each instalment is the term's share rounded to money scale; the last takes the remainder, so the instalments **add up to the total exactly**; a share that rounds to nothing is dropped, so no instalment is ever zero.

## Responses

- `SalesInvoiceResponse` and `SupplierInvoiceResponse` gain `instalments: [{ dueOn, amount }]` — when the document falls due and how much on each day, oldest first. **Empty** when nothing says (a sales invoice with neither a term nor net days).
- `JournalLineView` (the lines of a journal entry) gains `dueOn?` — set on the receivable / payable lines.
- The open-item reads (B-022, B-023) already carry `dueOn` per item; they now have real values. `GET /customers/{id}/open-items` and `GET /suppliers/{id}/open-items` show one `BILL` item per instalment still open.

## What I ask you to do

1. **Done for you, to keep `pnpm check` green:** `web/src/generated/openapi.json` and `schema.d.ts` regenerated (additive: three paths, six schemas, nothing removed), `api-inventory.md` refreshed, the sales and supplier invoice request mappers name the new field (`paymentTermId: undefined`), and one test fixture has `instalments: []`. No screen changed.
2. When a screen is wanted (a payment-terms setup list and form; a term picker on the invoice forms; showing an invoice's instalments), **present the design first**.

## Log

- 2026-10-24 · backend · OPEN — written with core plan 43 slice X3e. Committed with the slice (the owner commits).

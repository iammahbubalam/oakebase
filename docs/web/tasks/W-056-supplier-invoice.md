# W-056 — Record a supplier invoice

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Bill received goods: record the supplier's invoice against receipt lines.

## Context
Creates the payable (AP).

## Scope
- form from a receipt: supplier invoice number, lines with quantity and unit cost, due date/terms
- invoice view with payment status and outstanding amount

## Non-goals
- VAT (deferred)

## Depends on
W-055.

## Backend endpoints
- `POST /api/v1/supplier-invoices` → 201 `SupplierInvoiceResponse` — PURCHASING.INVOICE @ organization — `Idempotency-Key` **required**
- `GET /api/v1/supplier-invoices/{id}` → 200 `SupplierInvoiceResponse` — PURCHASING.READ (filters) @ organization

## Business rules
`PURCHASING.INVOICE_EXCEEDS_RECEIPT`, `…INVOICE_COST_MISMATCH`, `…DUPLICATE_SUPPLIER_INVOICE_NO`, `…DUE_DATE_UNRESOLVABLE`, `…REQUIRED_ACCOUNT_NOT_CONFIGURED` (charts are automatic since plan 18b, so rare).

## Server / client
Pattern *Document with commands* (`ui-ux-patterns.md` §4): server document view; each command is a client button + confirm dialog (W-022).

## Data flow
Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the document, its list, and linked documents.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(PURCHASING.INVOICE, organization)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/purchasing/invoices/**`

## Acceptance
- invoice shows UNPAID with the amount outstanding

## Tests
Component.

## Manual check
From a receipt → *Record invoice* `INV-77` → saved → status UNPAID, outstanding = total.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
- Mappers: `toSupplierInvoiceRow`, `toSupplierInvoiceDetail`, `INVOICE_PAYMENT_STATUS` status metadata (`UNPAID`, `PARTIALLY_PAID`, `PAID`); unit-tested in `mappers.test.ts`.
- Schemas: `supplierInvoiceLineSchema`, `supplierInvoiceFormSchema`, `INVOICE_FORM_FIELDS`, `INVOICE_ERROR_FIELDS`, `toRecordSupplierInvoiceRequest`.
- Cache keys & queries: `invoicesKeys.all`, `list`, `detail`, `fetchSupplierInvoicesPage`.
- Loaders: `loadSupplierInvoicesScreen` and `loadSupplierInvoiceDetail`.
- Policies & Mutations: `canInvoicePurchasing`, `useCreateSupplierInvoice` (with required `Idempotency-Key`).
- UI Components: `<SupplierInvoicesTable>`, `<SupplierInvoiceDetailView>`, `<SupplierInvoiceForm>`.
- Routes: `/[org]/purchasing/invoices`, `/[org]/purchasing/invoices/new`, `/[org]/purchasing/invoices/[id]`.
- Verification: `pnpm check` and `pnpm build` passing with zero errors.

## Audit 2026-10-10 — status set back to IN_PROGRESS (historical: the gaps below were found then; the slice notes at the end say what was fixed since)
See `../audit-2026-10-10.md` (findings C1–C6, M1–M8). Open gaps for this task:
- Form asks for a raw 'Receipt line ID' pre-filled with a random UUID (can never exist); scope is 'form from a receipt'. Float-computed totals; default occurredAt/invoiceDate wrong by the org UTC offset; supplier list truncated at 100.

## Slice notes since the audit (kept when the file was restored, 2026-10-11)
- **Slice C: supplier picker reads every active supplier (no 100-row cut-off).**

## Completion notes (plan D2, 2026-10-10)
Built per `../plans/D2-invoice-and-payment.md`. **Record supplier invoice** from the receipt page (primary button), or Invoices → New supplier invoice → choose a receipt → `/purchasing/invoices/new?receiptId=`. Supplier and branch come from the receipt; every receipt line is pre-filled with the received quantity and cost (quantity cannot exceed what was received; an empty row is not billed); invoice date defaults to today and arrival time to now in the organization's clock; due date optional (empty = supplier terms; `DUE_DATE_UNRESOLVABLE` shown on the field); exact live line and invoice totals; refusals (duplicate number, already invoiced, exceeds receipt) land on their field and keep the input. No UUID is typed anywhere. Detail pages of invoices, receipts, payments, direct purchases and orders now reject another organization's record. Tests: schema (12), form component (5), e2e: receipt → invoice → *Unpaid* with the exact total.

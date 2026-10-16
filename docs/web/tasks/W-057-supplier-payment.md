# W-057 — Record a supplier payment

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Pay a supplier invoice or direct purchase, fully or in part.

## Context
Settles AP through payment allocation.

## Scope
- form: amount, method, reference, business date, the document being paid
- payment view

## Non-goals
- paying several invoices in one payment (one document per payment)

## Depends on
W-056.

## Backend endpoints
- `POST /api/v1/supplier-payments` → 201 `SupplierPaymentResponse` — PURCHASING.PAY @ organization — `Idempotency-Key` **required**
- `GET /api/v1/supplier-payments/{id}` → 200 `SupplierPaymentResponse` — PURCHASING.READ (filters) @ organization

## Business rules
Methods CASH, BANK_TRANSFER, MOBILE_BANKING, CHEQUE; paid document SUPPLIER_INVOICE or DIRECT_PURCHASE; `ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE`; `PURCHASING.PAID_DOCUMENT_NOT_FOUND` (also for out-of-scope).

## Server / client
Pattern *Form* (`ui-ux-patterns.md` §3): server page loads options (id + label only); the form is a client leaf.

## Data flow
Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the document, its list, and linked documents.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(PURCHASING.PAY, organization)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/purchasing/payments/**`

## Acceptance
- partial → PARTIALLY_PAID; overpay → message

## Tests
Component.

## Manual check
Invoice → *Pay* half → PARTIALLY_PAID; pay more than remains → "larger than what the invoice still owes".

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
- Mappers: `toSupplierPaymentRow`, `toSupplierPaymentDetail`, `PAYMENT_METHOD_LABELS`, `PAID_DOCUMENT_LABELS`; unit-tested in `mappers.test.ts`.
- Schemas: `supplierPaymentFormSchema`, `PAYMENT_FORM_FIELDS`, `PAYMENT_ERROR_FIELDS`, `paymentFormDefaults`, `toRecordSupplierPaymentRequest`.
- Cache keys & queries: `paymentsKeys.all`, `list`, `detail`, `fetchSupplierPaymentsPage`.
- Loaders: `loadSupplierPaymentsScreen` and `loadSupplierPaymentDetail`.
- Policies & Mutations: `canPayPurchasing`, `useCreateSupplierPayment` (with required `Idempotency-Key`).
- UI Components: `<SupplierPaymentsTable>`, `<SupplierPaymentDetailView>`, `<SupplierPaymentForm>`.
- Routes: `/[org]/purchasing/payments`, `/[org]/purchasing/payments/new`, `/[org]/purchasing/payments/[id]`.
- Verification: `pnpm check` and `pnpm build` passing with zero errors.

## Audit 2026-10-10 — status set back to IN_PROGRESS (historical: the gaps below were found then; the slice notes at the end say what was fixed since)
See `../audit-2026-10-10.md` (findings C1–C6, M1–M8). Open gaps for this task:
- Form asks for a typed 'Document ID' UUID instead of picking from open invoices/direct purchases. Default occurredAt wrong by the org UTC offset; supplier list truncated at 100.

## Slice notes since the audit (kept when the file was restored, 2026-10-11)
- **Slice C: same; money documents stay organization-level.**

## Completion notes (plan D2, 2026-10-10)
Built per plan D2. **Record payment** from the invoice page or direct purchase page (shown while something is owed and the user may pay), or Payments → Record payment → choose from everything still owed (invoices and direct purchases, oldest first) → `/purchasing/payments/new?documentType=&documentId=`. The document fixes supplier and branch; the amount is pre-filled with the whole outstanding balance ("Pay in full" restores it), must be above 0 and not above what is owed; method, reference, paid-on (organization clock), memo. `ALLOCATION_EXCEEDS_REMAINING_BALANCE` is explained on the amount. Tests: schema (incl. the audit's survivor mutation, zero amount), form component (5), e2e: pay in two parts → *Partially paid* → *Paid*, no payment button left, "Nothing is waiting to be paid".

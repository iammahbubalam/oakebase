# W-065 — Customer receipts

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Record money received from a customer against a sales invoice.

## Context
Settles AR through payment allocation.

## Scope
- form: amount, method, reference, business date, invoice
- receipt view

## Non-goals
- unallocated advances (the backend requires a paid document)

## Depends on
W-064.

## Backend endpoints
- `POST /api/v1/customer-receipts` → 201 `CustomerReceiptResponse` — SALES.RECEIVE @ organization — `Idempotency-Key` **required**
- `GET /api/v1/customer-receipts/{id}` → 200 `CustomerReceiptResponse` — SALES.READ (filters) @ organization

## Business rules
Methods CASH, BANK_TRANSFER, MOBILE_BANKING, CHEQUE; `ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE`; `SALES.PAID_DOCUMENT_NOT_PAYABLE`; `SALES.RECEIVE` at the organization.

## Server / client
Pattern *Form* (`ui-ux-patterns.md` §3): server page loads options (id + label only); the form is a client leaf.

## Data flow
Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the document, its list, and linked documents.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(SALES.RECEIVE, organization)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/sales/receipts/**`

## Acceptance
- full payment → invoice PAID

## Tests
Component.

## Manual check
Invoice → *Receive payment* full amount, CASH → invoice PAID.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

## Completion notes (plan D5, 2026-10-11)
Built per plan D5. **Record receipt** from the invoice page, or Customer receipts → Record receipt → choose from everything still owed (oldest first) → `/sales/receipts/new?invoiceId=`. The invoice fixes customer and branch; amount pre-filled with the whole outstanding balance ("Receive in full"), above 0 and not above what is owed; method, reference, received-on (organization clock), memo; `ALLOCATION_EXCEEDS_REMAINING_BALANCE` explained on the amount. Receipts list and detail (links back to the invoice). Needs `SALES.RECEIVE` at the organization. Tests: schema (6), form component (4), e2e: two-part receipt → *Partially paid* → *Paid*, no button left, "Nothing is waiting to be received".

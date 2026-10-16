# W-064 — Sales invoices: record against deliveries, view

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Bill delivered goods; see payment status and what is outstanding.

## Context
Creates the receivable (AR).

## Scope
- invoice form from deliveries: delivery lines and quantities
- invoice view with payment status and outstanding

## Non-goals
- printable invoice (BACKLOG — waits for VAT)

## Depends on
W-063.

## Backend endpoints
- `POST /api/v1/sales-invoices` → 201 `SalesInvoiceResponse` — SALES.READ, SALES.SELL @ organization or warehouse — `Idempotency-Key` **required**
- `GET /api/v1/sales-invoices/{id}` → 200 `SalesInvoiceResponse` — SALES.READ (filters) @ organization

## Business rules
`SALES.INVOICE_EXCEEDS_DELIVERY`, `SALES.DELIVERY_LINE_NOT_INVOICEABLE`; payment status UNPAID/PARTIALLY_PAID/PAID.

## Server / client
Pattern *Document with commands* (`ui-ux-patterns.md` §4): server document view; each command is a client button + confirm dialog (W-022).

## Data flow
Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the document, its list, and linked documents.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(SALES.SELL, delivery's warehouse)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/sales/invoices/**`

## Acceptance
- invoice outstanding = total; invoicing more than delivered → message

## Tests
Component.

## Manual check
From a delivery → *Invoice* → UNPAID, outstanding shown in ৳.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

## Completion notes (plan D5, 2026-10-11)
Built per `../plans/D5-sales-invoice-and-receipt.md`. **Record sales invoice** from the delivery page (primary button), or Sales invoices → New sales invoice → choose a delivery → `/sales/invoices/new?deliveryId=`. Customer and branch come from the delivery; every delivery line is pre-filled with the delivered quantity at the **order's price** (editable; a row left empty is not billed; billing more than was delivered is blocked on the row); dated now in the organization's clock; exact live line and invoice totals; refusals (already invoiced, exceeds delivery, reversed delivery) shown on the lines with the typed values kept. Invoices list (customer, date, total, outstanding, payment status; URL filters parsed) and invoice page (lines, amounts, **Record receipt** while money is owed). Warehouse-scope rule honoured: invoicing needs `SALES.READ` at the organization and `SALES.SELL` at the delivery's warehouse. One delivery per invoice (consolidation across deliveries is a later enhancement). Tests: schema (7), form component (4), policies matrix additions, e2e `sales-flow.spec.ts`.

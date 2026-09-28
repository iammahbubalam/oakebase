# W-064 — Sales invoices: record against deliveries, view

## Status
BACKLOG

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

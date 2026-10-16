# W-066 — Quick sale (counter)

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Sell in one step at the counter: order → delivery → invoice (→ receipt if paid now).

## Context
The busiest screen for a sales counter; phone/tablet per Q-07.

## Scope
- fast line entry (product, unit, quantity, price suggestion)
- customer: existing (phone lookup) or new inline (`newCustomer`)
- paid now: amount + method
- result: links to all created documents
- keyboard-first entry

## Non-goals
- offline mode (deferred)
- receipt printing (BACKLOG)

## Depends on
W-013, W-040 (phone lookup), W-067, W-020.

## Backend endpoints
- `POST /api/v1/sales-orders/quick-sale` → 201 `QuickSaleResponse` — SALES.READ, SALES.RECEIVE, SALES.SELL @ organization or warehouse — `Idempotency-Key` **required**
- `GET /api/v1/customers/lookup?organizationId*&phone*` → 200 `CustomerView` — CUSTOMER.READ (filters) @ organization
- `GET /api/v1/sales-prices/suggest?organizationId*&customerId*&productId*&uomId*` → 200 `PriceSuggestionResponse` — SALES.READ (filters) @ organization

## Business rules
`SALES.QUICK_SALE_CUSTOMER_REQUIRED`, `…PAYMENT_METHOD_REQUIRED`, `…NOTHING_TO_PAY`, plus every confirm/deliver/invoice rule; one `Idempotency-Key` covers the whole sale. `SALES.SELL` at the warehouse (+ `SALES.RECEIVE` when paid now).

## Server / client
Pattern *Form* (`ui-ux-patterns.md` §3): server page loads options (id + label only); the form is a client leaf. Mostly client (fast entry); keep the page shell server.

## Data flow
Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the document, its list, and linked documents.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(SALES.SELL, counter's warehouse)` passes **and** the status allows them; the backend re-checks both.

## Performance
Target interaction latency < 100 ms per keystroke; bundle within the form budget; measured on a mid-range phone if Q-07 says phone.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/sales/quick-sale/page.tsx` and its client form

## Acceptance
- one press creates four documents once, even if pressed twice
- works at phone width if Q-07 requires

## Tests
Component: key reuse, line entry by keyboard.

## Manual check
*Quick sale* → phone lookup → 2 lines → paid 500 CASH → *Complete sale* (double-click it) → one order, delivery, invoice, receipt; stock reduced once.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-07 → decided, ADR-014, Q-11 → decided, ADR-018

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

## Completion notes (plan F4, 2026-10-11)
Quick sale at `/sales/quick-sale` (Sales hub card, button on the sales orders list): existing customer (name, code or phone) or a new one; lines priced from the customer's price, else the list price; payment none / part / full by cash, bank, mobile banking or cheque; one Idempotency-Key, a second press is ignored; the result links to the order, delivery, invoice and receipt. The line editor was extracted from the sales order form (`SalesLinesEditor`) and is shared. Without `SALES.RECEIVE` every sale is on account.

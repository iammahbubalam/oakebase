# W-058 — Direct purchase (no PO)

## Status
REVIEW

## System
Feature modules

## Objective
Record an informal purchase received on the spot (e.g. milk bought off a farmer's cart).

## Context
Creates stock and a payable in one act; settled later by W-057.

## Scope
- form: supplier, warehouse, lines, business date
- view

## Non-goals
- paying in the same step (separate PURCHASING.PAY act)

## Depends on
W-043, W-048.

## Backend endpoints
- `POST /api/v1/direct-purchases` → 201 `DirectPurchaseResponse` — PURCHASING.DIRECT_PURCHASE @ warehouse — `Idempotency-Key` **required**
- `GET /api/v1/direct-purchases/{id}` → 200 `DirectPurchaseResponse` — PURCHASING.READ (filters) @ warehouse

## Business rules
`PURCHASING.DIRECT_PURCHASE` at the receiving warehouse; supplier and products must be active.

## Server / client
Pattern *Form* (`ui-ux-patterns.md` §3): server page loads options (id + label only); the form is a client leaf.

## Data flow
Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the document, its list, and linked documents.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(PURCHASING.DIRECT_PURCHASE, receiving warehouse)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/purchasing/direct/**`

## Acceptance
- stock rises; payable appears on the supplier statement

## Tests
Component.

## Manual check
*Direct purchase* 50 L milk from a supplier into WH-MAIN → stock +50; supplier statement shows it.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-07 → decided, ADR-014

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
- Mappers: `toDirectPurchaseRow`, `toDirectPurchaseDetail`; unit-tested in `mappers.test.ts`.
- Schemas: `directPurchaseLineSchema` (with optional batch tracking details: batchNo, manufacturedOn, expiresOn), `directPurchaseFormSchema`, `DIRECT_PURCHASE_FORM_FIELDS`, `DIRECT_PURCHASE_ERROR_FIELDS`, `directPurchaseFormDefaults`, `toRecordDirectPurchaseRequest`.
- Cache keys & queries: `directPurchasesKeys.all`, `list`, `detail`, `fetchDirectPurchasesPage`.
- Loaders: `loadDirectPurchasesScreen` and `loadDirectPurchaseDetail`.
- Policies & Mutations: `canDirectPurchase`, `useCreateDirectPurchase` (with required `Idempotency-Key`).
- UI Components: `<DirectPurchasesTable>`, `<DirectPurchaseDetailView>`, `<DirectPurchaseForm>` (with batch tracking fields for batch-tracked items).
- Routes: `/[org]/purchasing/direct`, `/[org]/purchasing/direct/new`, `/[org]/purchasing/direct/[id]`.
- Verification: `pnpm check` and `pnpm build` passing with zero errors.

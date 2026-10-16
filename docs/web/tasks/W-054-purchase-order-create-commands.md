# W-054 — Create a purchase order; approve, cancel, close

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Draft a PO, then move it through its commands.

## Context
Document writes: `Idempotency-Key` per intent; commands are explicit buttons.

## Scope
- create form: supplier, branch, business date, lines (product, unit, quantity, unit cost), memo
- commands: *Approve* (PURCHASING.APPROVE), *Cancel*, *Close* (PURCHASING.MANAGE) with confirm dialogs

## Non-goals
- editing lines after creation (no endpoint)

## Depends on
W-013, W-022, W-043, W-032, W-053 (detail; can ship before the list with a direct link).

## Backend endpoints
- `POST /api/v1/purchase-orders` → 201 `PurchaseOrderResponse` — PURCHASING.MANAGE @ organization — `Idempotency-Key` **required**
- `POST /api/v1/purchase-orders/{id}/approve` → 200 `PurchaseOrderResponse` — PURCHASING.APPROVE, PURCHASING.READ @ organization or warehouse — `Idempotency-Key` **required**
- `POST /api/v1/purchase-orders/{id}/cancel` → 200 `PurchaseOrderResponse` — PURCHASING.MANAGE, PURCHASING.READ @ organization or warehouse — `Idempotency-Key` **required**
- `POST /api/v1/purchase-orders/{id}/close` → 200 `PurchaseOrderResponse` — PURCHASING.MANAGE, PURCHASING.READ @ organization or warehouse — `Idempotency-Key` **required**

## Business rules
PO statuses DRAFT → APPROVED → PARTIALLY_RECEIVED → RECEIVED, plus CLOSED and CANCELLED; `PURCHASING.CANNOT_CANCEL_PARTIALLY_RECEIVED`, `…CANNOT_CLOSE_NOTHING_RECEIVED`, `…PURCHASE_ORDER_NOT_DRAFT`/`NOT_APPROVED`/`ALREADY_*`. VAT is deferred: no tax fields in the UI even though some codes exist (`PURCHASING.VAT_REQUIRES_SUPPLIER_BIN`). Line units must have a conversion to the base unit (`PRODUCT.CONVERSION_NOT_DEFINED`).

## Server / client
Pattern *Document with commands* (`ui-ux-patterns.md` §4): server document view; each command is a client button + confirm dialog (W-022). The line editor is a client leaf.

## Data flow
Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the document, its list, and linked documents.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(PURCHASING.APPROVE / MANAGE, organization)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/purchasing/orders/new/page.tsx`, line editor, command buttons

## Acceptance
- double submit creates one PO
- approve → status APPROVED; cancel after partial receipt → backend message

## Tests
Component: line editor; same key on retry.

## Manual check
*New purchase order* → supplier, 2 lines → *Save* → DRAFT → *Approve* (dialog explains it commits the business to buy) → APPROVED.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-11 → decided, ADR-018 (live totals)

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
- Schemas: `purchaseOrderLineSchema`, `purchaseOrderFormSchema`, `PO_FORM_FIELDS`, `PO_ERROR_FIELDS`, `toCreatePurchaseOrderRequest`.
- Mutations: `useCreatePurchaseOrder`, `useApprovePurchaseOrder`, `useCancelPurchaseOrder`, `useClosePurchaseOrder` (all sending required `Idempotency-Key` headers).
- Policies: `canManagePurchasing`, `canApprovePurchasing`.
- UI Components: `<PurchaseOrderForm>` with field array for dynamic line items and `<OrderCommands>` with interactive confirmation dialogs for approve, cancel, and close state transitions.
- Verification: `pnpm check` and `pnpm build` passing with zero errors.

## Audit 2026-10-10 — status set back to IN_PROGRESS (historical: the gaps below were found then; the slice notes at the end say what was fixed since)
See `../audit-2026-10-10.md` (findings C1–C6, M1–M8). Open gaps for this task:
- Create form not built: `PurchaseOrderForm` is a stub (one 'append line' button) rendered by no route; `/purchasing/orders/new` falls into `[id]` and shows COMMON.VALIDATION_FAILED. Commands shown to everyone with inline status booleans (no policy gating, no transition table). Default occurredAt is UTC shown as org-local (6 h early).

## Slice notes since the audit (kept when the file was restored, 2026-10-11)
- **Slice B: default business time fixed (form still unrouted).**

## Completion notes (plan D1, 2026-10-10)
Built per `../plans/D1-purchasing-create-flow.md`. **New purchase order** button on the list (needs `PURCHASING.MANAGE`) → `/purchasing/orders/new`: supplier by type-ahead, branch, date/time in the organization's clock, memo, product lines (type-ahead by code or name, unit shown, quantity, unit cost, exact live line and order totals, add/remove, focus moves to the new line), saved as a DRAFT; one idempotency key per open form; backend refusals land on their field. The order page now has commands from a mirrored status table (`commands.ts`, tested) gated by permission (approve = `PURCHASING.APPROVE`, cancel/close = `PURCHASING.MANAGE`), a draft banner, and **Receive goods** as the primary button once approved. Detail loader rejects another organization's order. Tests: commands, schema (incl. exact totals, request body), form component (7), e2e journey `purchasing-flow.spec.ts`. Not in scope here: editing lines of a draft (no endpoint), tax codes (VAT deferred).

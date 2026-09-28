# W-038 — Units of measure and tax codes (global lists)

## Status
BACKLOG

## System
Feature modules

## Objective
Manage the deployment-wide units and tax codes.

## Context
Both are global (not per organization); reads need the permission held anywhere.

## Scope
- units: list (cursor), create, edit
- tax codes: list (cursor), create, edit — **display only what exists; no VAT computation anywhere** (VAT deferred)

## Non-goals
- VAT behaviour (deferred phase)
- archiving (the backend has no archive for these)

## Depends on
W-027 (list pattern proven).

## Backend endpoints
- `GET /api/v1/uoms?cursor&limit` → 200 `CursorPageUomView` — CATALOG.UOM_READ, super admin (global)
- `GET /api/v1/uoms/{id}` → 200 `UomView` — CATALOG.UOM_READ, super admin (global)
- `POST /api/v1/uoms` → 201 `UomView` — CATALOG.UOM_MANAGE (global) — `Idempotency-Key` optional
- `PUT /api/v1/uoms/{id}` → 200 `UomView` — CATALOG.UOM_MANAGE (global) — `If-Match` **required**
- `GET /api/v1/tax-codes?cursor&limit` → 200 `CursorPageTaxCodeView` — CATALOG.TAX_CODE_READ, super admin (global)
- `GET /api/v1/tax-codes/{id}` → 200 `TaxCodeView` — CATALOG.TAX_CODE_READ, super admin (global)
- `POST /api/v1/tax-codes` → 201 `TaxCodeView` — CATALOG.TAX_CODE_MANAGE (global) — `Idempotency-Key` optional
- `PUT /api/v1/tax-codes/{id}` → 200 `TaxCodeView` — CATALOG.TAX_CODE_MANAGE (global) — `If-Match` **required**

## Business rules
Codes unique across the deployment (`CATALOG.UOM_CODE_TAKEN`, `CATALOG.TAX_CODE_TAKEN`). Global keys (`["global", …]`). Tax codes exist in the backend but VAT is a deferred phase (rule A8) — ask the owner before showing tax codes to anyone but admins.

## Server / client
Pattern *List* (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow
Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates send an optional `Idempotency-Key` per intent (accepted since core plan 19e), so a retried create replays instead of failing with `…CODE_TAKEN`. Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/catalog/{units,tax-codes}/**`

## Acceptance
- new unit appears in the product form's unit select

## Tests
Component: list/form.

## Manual check
*Catalog setup → Units → New* → `CRATE` "Crate" → saved → open *New product* → CRATE is in the unit list.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-14 → decided, ADR-021 (confirm VAT stays hidden)

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

# W-038 — Units of measure and tax codes (global lists)

## Status

REVIEW — built and checked; waiting for the owner's hand check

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

Pattern _List_ (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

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

_Catalog setup → Units → New_ → `CRATE` "Crate" → saved → open _New product_ → CRATE is in the unit list.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

Q-14 → decided, ADR-021 (confirm VAT stays hidden)

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-29. `features/catalog/units/**` and `tax-codes/**`, routes `/[org]/catalog/units` and
`/tax-codes`; global keys (`globalKey`) — both lists are deployment-wide. Units: create, rename (no
archive in the backend). Tax codes: create, edit name / rate (0–100, ≤ 2 decimals — the backend's
`TaxCode` rule) / price-inclusive; the two ledger accounts are carried over unchanged on edit (the PUT
replaces them; choosing accounts belongs to the VAT phase). A banner says tax codes are recorded for
later and no tax is calculated yet (rule A8). Note: this task pointed at ADR-021 for "VAT stays
hidden", but ADR-021 is about Bangla/dark mode — rule A8 is what applies; the screen is shown only to
users holding `CATALOG.TAX_CODE_READ`. Checked by `e2e/catalog-setup.spec.ts`: a new unit is offered
in the product form's base-unit select; rename; tax-code rate validation (150 refused, 7.5 → "7.5%").

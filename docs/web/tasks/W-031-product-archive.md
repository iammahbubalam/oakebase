# W-031 — Archive and activate a product

## Status
REVIEW — built and checked; waiting for the owner's hand check

## System
Feature modules

## Objective
Archive and reactivate as explicit commands, with a light confirmation.

## Context
Rule A7 (never delete master data); command endpoints, no `If-Match`.

## Scope
- *Archive* (confirm dialog naming the product) and *Activate* buttons on the detail page
- 409 `COMMON.ALREADY_ARCHIVED`/`ALREADY_ACTIVE` → reload the product and say so
- invalidate detail + list

## Non-goals
- bulk archive

## Depends on
W-022, W-028.

## Backend endpoints
- `POST /api/v1/products/{id}/archive` → 200 `ProductView` — CATALOG.PRODUCT_MANAGE @ organization
- `POST /api/v1/products/{id}/activate` → 200 `ProductView` — CATALOG.PRODUCT_MANAGE @ organization

## Business rules
Archived records cannot be modified (`COMMON.ARCHIVED`) — edit is hidden while archived.

## Server / client
Client buttons + dialog; the rest server.

## Data flow
Door 3; then `router.refresh()` for the server-rendered detail.

## States
idle · confirming · pending · error · done.

## Security
Button shown only with `CATALOG.PRODUCT_MANAGE` at the organization.

## Performance
n/a.

## Accessibility
Dialog focus rules (W-022).

## Files
- add `src/features/catalog/products/components/archive-product-button.client.tsx`

## Acceptance
- archive → banner + *Activate*; activate → back to normal
- archiving in another tab first → clear message, no crash

## Tests
Component: 409 path.

## Manual check
Product detail → *Archive* → dialog names the product → *Archive product* → banner "Archived". *Activate* → normal again. In two tabs, archive in A, then *Archive* in B → "already archived" and the page updates.

## Risks
none

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
2026-09-28. `product-status-button.client.tsx`: *Archive* behind the confirm dialog naming the product;
*Activate* directly; `COMMON.ALREADY_ARCHIVED/ALREADY_ACTIVE` → the page refreshes and a toast says so.
Checked live: archive → banner and only *Activate*; archive in tab B after A → "It was already
archived." and B updates; activate → *Edit* back.

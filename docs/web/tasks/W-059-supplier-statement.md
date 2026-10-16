# W-059 — Supplier statement

## Status

REVIEW

## System

Feature modules

## Objective

A supplier's invoices and payments in date order with the running outstanding balance.

## Context

Read-only; pure Server Components (no client cache).

## Scope

- date range in the URL
- rows link to their documents

## Non-goals

- aging report (reporting deferred)

## Depends on

W-057.

## Backend endpoints

- `GET /api/v1/suppliers/{supplierId}/statement?organizationId*&from&to` → 200 `array of SupplierStatementLineResponse` — PURCHASING.READ @ organization

## Business rules

`PURCHASING.READ`; amounts are backend values.

## Server / client

Read-only server page (no TanStack) — `server-client-boundary.md` option (a) hybrid.

## Data flow

Door 1 only.

## States

loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security

Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance

Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility

Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files

- add `src/app/(app)/[org]/suppliers/[id]/statement/page.tsx`

## Acceptance

- running balance matches the backend's

## Tests

Mapper.

## Manual check

Supplier → _Statement_ → last 30 days → invoice then payment, outstanding decreasing.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

- Mappers: `toSupplierStatementRow`, `getStatementDocumentHref` linking to invoices, direct purchases, and payments with typed Next.js Routes; unit-tested in `mappers.test.ts`.
- Schemas & Loaders: `statementFiltersSchema` (from, to), `loadSupplierStatement`.
- UI Components: `<SupplierStatementTable>` with scaled decimal running balance calculation and `<MoneyText>`, `<StatementFiltersForm>` managing date range URL search parameters.
- Detail Integration: Added "Statement" action button on `<SupplierDetail>` linking directly to `/[org]/suppliers/[id]/statement`.
- Routes: `src/app/(app)/[org]/suppliers/[id]/statement/page.tsx`.
- Verification: `pnpm check` and `pnpm build` passing with zero errors.

## Slice notes since the audit (kept when the file was restored, 2026-10-11)

- **Slice B: dates in organization timezone, sign test exact.**

# W-075 — Journal entries of a document (+ journal list when available)

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Show the journal entries a document produced, and the journal as a list.

## Context
`GET /ledger/entries?sourceDocType&sourceDocId` gives a document's entries; `GET /journal-entries` (core plan 18e) lists the journal with account codes and names on lines (core plan 19b).

## Scope
- "Accounting" section on document pages (deliveries, invoices, receipts, payments, goods receipts, direct purchases)
- journal list page with its backend filters

## Non-goals
- —

## Depends on
W-063 … W-065 or W-055 … W-058 (a document page to hang it on).

## Backend endpoints
- `GET /api/v1/ledger/entries?organizationId*&sourceDocType*&sourceDocId*` → 200 `array of JournalEntryView` — ACCOUNTING.READ @ organization
- `GET /api/v1/journal-entries?organizationId*&branchId&sourceDocType&accountId&from&to&cursor&limit` → 200 `CursorPageJournalEntryView` — ACCOUNTING.READ (filters) @ organization
- `GET /api/v1/journal-entries/{id}` → 200 `JournalEntryView` — ACCOUNTING.READ (filters) @ organization

## Business rules
`ACCOUNTING.READ`; source doc types from `SourceDocType`.

## Server / client
Read-only server section.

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
- add `src/features/accounting/journal/components/document-journal.tsx`

## Acceptance
- a delivery shows Dr COGS / Cr Inventory lines

## Tests
Mapper.

## Manual check
Open a delivery → *Accounting* section → COGS and Inventory lines with equal amounts.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

## Completion notes (plan F8, 2026-10-11)
A **Journal** section under the sales invoice, delivery, customer receipt, goods receipt, supplier invoice, direct purchase and supplier payment pages (users who may read accounting): the entries the document posted with their lines, linked to the journal. Streamed in a Suspense boundary so the document is not held up. The general journal list exists as W-073.

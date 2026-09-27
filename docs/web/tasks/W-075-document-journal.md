# W-075 — Journal entries of a document (+ journal list when available)

## Status
BACKLOG

## System
Feature modules

## Objective
From any posted document, show the journal entries it produced.

## Context
`GET /ledger/entries?sourceDocType&sourceDocId` exists; a journal **list** does not (G-1).

## Scope
- "Accounting" section on document pages (deliveries, invoices, receipts, payments, receipts of goods, direct purchases)
- journal list page once core plan 18e adds it

## Non-goals
- —

## Depends on
W-063 … W-065 or W-055 … W-058 (a document page to hang it on); journal list part **BLOCKED on 18e**.

## Backend endpoints
- `GET /api/v1/ledger/entries?organizationId*&sourceDocType*&sourceDocId*` — Journal entries for a source document — ACCOUNTING.READ @ org
- `GET /api/v1/journal-entries/{id}` — Get one — ACCOUNTING.READ @ org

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
- add `src/features/accounting/components/document-journal.tsx`

## Acceptance
- a delivery shows Dr COGS / Cr Inventory lines

## Tests
Mapper.

## Manual check
Open a delivery → *Accounting* section → COGS and Inventory lines with equal amounts.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-B08

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

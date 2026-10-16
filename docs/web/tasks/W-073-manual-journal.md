# W-073 — Manual journal entries: post, view, reverse

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Post a balanced manual (or opening-balance) entry and reverse one.

## Context
Ledgers are append-only; corrections are reversing entries (rule A6).

## Scope
- entry form: branch, business date, type MANUAL/OPENING_BALANCE, memo, lines (account, debit/credit, partner if needed)
- entry view
- *Reverse* with business date

## Non-goals
- editing an entry (never)
- reversing entries owned by documents (backend refuses: `ACCOUNTING.ENTRY_OWNED_BY_DOCUMENT`)

## Depends on
W-071, W-013, W-022.

## Backend endpoints
- `POST /api/v1/journal-entries` → 201 `JournalEntryView` — ACCOUNTING.POST @ organization — `Idempotency-Key` **required**
- `GET /api/v1/journal-entries/{id}` → 200 `JournalEntryView` — ACCOUNTING.READ (filters) @ organization
- `POST /api/v1/journal-entries/{id}/reverse` → 201 `JournalEntryView` — ACCOUNTING.POST @ organization — `Idempotency-Key` **required**

## Business rules
Debits = credits (backend enforces); `ACCOUNTING.ACCOUNT_NOT_POSTABLE`, `…ALREADY_REVERSED`, `…CANNOT_REVERSE_A_REVERSAL`, `…ENTRY_HAS_ALLOCATIONS`, `…ENTRY_OWNED_BY_DOCUMENT`. Balance shown as backend feedback — no client arithmetic unless Q-11 approves a decimal library.

## Server / client
Pattern *Document with commands* (`ui-ux-patterns.md` §4): server document view; each command is a client button + confirm dialog (W-022).

## Data flow
Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the document, its list, and linked documents.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(ACCOUNTING.POST, organization)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/accounting/journal/**`

## Acceptance
- unbalanced entry → backend message; reverse → a new reversing entry linked to the original

## Tests
Component: line editor.

## Manual check
*New journal entry* Dr Cash 1000 / Cr Share capital 1000 → posted → *Reverse* → a reversing entry appears.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-11 → decided, ADR-018

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

## Completion notes (plan F8, 2026-10-11)
Journal at `/accounting/journal`: filters (source, account, dates), entry page with lines and totals, **New journal entry** (account type-ahead, debit/credit per line, live exact totals with "Balanced" / "Out by", "Balance with a line", refused before the request when unequal), **Reverse** with a date for manual and opening entries (documents are reversed from their own page).

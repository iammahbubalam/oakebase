# W-022 — Confirmation dialog for irreversible business commands

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Design system

## Objective

One dialog that states the consequence in plain words and uses a verb button, for commands that cannot be undone.

## Context

`ui-ux-patterns.md` → Confirmations: confirm order, approve PO, post journal, record payment/receipt, deliver, receive, close period, reverse.

## Scope

- `components/patterns/confirm-dialog.client.tsx`: title, consequence text (server-rendered children), verb button, pending state, error area
- focus management and Escape

## Non-goals

- "Are you sure?" on harmless actions

## Depends on

W-017.

## Backend endpoints

n/a.

## Business rules

Posted documents are append-only; corrections are reversals (rule A6).

## Server / client

Client wrapper; consequence text passed as children from the server (rule C4).

## Data flow

Hosts a mutation from W-013.

## States

open, pending, error, done.

## Security

n/a.

## Performance

n/a.

## Accessibility

`role="alertdialog"`, focus trapped, initial focus on Cancel for destructive commands.

## Files

- add `src/components/patterns/confirm-dialog.client.tsx` (+ test)

## Acceptance

- used by two features before it counts as a pattern

## Tests

Component: focus, Escape, pending disables both buttons.

## Manual check

Covered in W-031 (archive product) and W-062 (confirm order).

## Risks

none

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `components/patterns/confirm-dialog.client.tsx` on Base UI's AlertDialog
(`role="alertdialog"`, focus trapped): title, consequence as children, verb button, Cancel focused
first for destructive commands, both buttons disabled while running, error shown in the dialog (it
stays open), cannot be closed mid-command. Used by archive product and remove conversion; counts as
a proven pattern once a second area uses it. Tests: focus, Escape, pending, error.

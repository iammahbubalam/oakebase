# W-016 — Design tokens and typography

## Status
BLOCKED

## System
Design system

## Objective
Fix the font bug, settle density, and give statuses semantic colour tokens.

## Context
`globals.css:10` maps `--font-sans` to itself — the loaded Geist font is never used; `next/font/google` needs internet at build time.

## Scope
- font: self-hosted (`next/font/local`) or system stack — per Q-15
- density scale (control and row heights) per Q-15
- tabular figures utility for numeric columns
- semantic status tokens (neutral, info, success, warning, danger)
- remove unused dark-mode block or keep it isolated (dark mode deferred)

## Non-goals
- dark mode
- new components

## Depends on
W-005; **Q-15**.

## Backend endpoints
n/a.

## Business rules
n/a.

## Server / client
CSS only.

## Data flow
n/a.

## States
n/a.

## Security
n/a.

## Performance
Self-hosted font subset; measure font bytes.

## Accessibility
Text and status colours meet WCAG AA contrast (checked with devtools).

## Files
- change `src/app/globals.css`, `src/app/layout.tsx`
- add `src/app/fonts/*` if self-hosted

## Acceptance
- computed `font-family` on `body` is the chosen font
- build works without internet
- status token contrast ≥ 4.5:1

## Tests
n/a — visual; checked by hand.

## Manual check
Open `/login` → DevTools → Elements → `body` → Computed → `font-family` shows the chosen font. Disconnect the network, `pnpm build` → succeeds.

## Risks
none

## Open questions
Q-15

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

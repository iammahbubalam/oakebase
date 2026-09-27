# W-020 — Formatters: money, quantity, dates in the organization's timezone

## Status
BLOCKED

## System
Design system

## Objective
One formatter per kind so every screen shows money, quantities and business dates the same way.

## Context
Rules H7, H8. Money and quantities arrive as JSON numbers (G-10); `occurredAt` is an instant; the organization has a `timezone`.

## Scope
- `domain/money.ts`: format per Q-11 (e.g. `Intl.NumberFormat("en-IN", {style:"currency", currency:"BDT"})`)
- `domain/quantity.ts`: up to 6 decimals, trailing zeros trimmed, unit code appended
- `domain/datetime.ts`: instant → organization timezone (`Intl.DateTimeFormat` with `timeZone`), and the reverse for date/time inputs
- `components/patterns/{money-text,datetime-text}.tsx`
- date/time input per Q-13

## Non-goals
- arithmetic on money (never)
- a date library unless Q-13 needs one (dependency checklist)

## Depends on
W-011 (timezone); **Q-11, Q-13**.

## Backend endpoints
n/a.

## Business rules
`NUMERIC(19,4)` money / `NUMERIC(19,6)` quantity; business time vs entry time (`CLAUDE.md` rule 9).

## Server / client
Pure functions; used on both sides.

## Data flow
n/a.

## States
n/a.

## Security
n/a.

## Performance
`Intl` formatters cached per locale/timezone.

## Accessibility
Money text readable by screen readers (currency not only a symbol).

## Files
- add `src/domain/{money,quantity,datetime}.ts` (+ tests)
- add the two pattern components

## Acceptance
- `123456.5` → `৳1,23,456.50` (if Q-11 = Indian grouping)
- `2026-09-27T18:30:00Z` in `Asia/Dhaka` → `28 Sep 2026, 00:30`
- entering 28 Sep 00:30 in Dhaka sends `2026-09-27T18:30:00Z`

## Tests
Unit with fixed timezones (never the machine's).

## Manual check
`pnpm test src/domain` → pass. Later visible on every document screen.

## Risks
Machine-timezone leaks into tests — always pass the timezone explicitly.

## Open questions
Q-11, Q-13

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

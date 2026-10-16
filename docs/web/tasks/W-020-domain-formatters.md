# W-020 — Formatters: money, quantity, dates in the organization's timezone

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Design system

## Objective

One formatter per kind so every screen shows money, quantities and business dates the same way — and exact live totals without floating point.

## Context

The backend sends money and quantities as **decimal strings** (`"375.0000"`, core plan 19f.1); `occurredAt` is an instant; the organization has a `timezone`. Decisions: ADR-018 (money), ADR-020 (dates).

## Scope

- `domain/decimal.ts`: parse a decimal string to a scaled `BigInt` (scale 4 money, 6 quantity), `add`, `multiply` (quantity × price → money, round half-up), `compare`, back to a string — no JS `number` anywhere
- `domain/money.ts`: `৳ 1,23,456.50` — `Intl.NumberFormat("en-IN", {style: "currency", currency: "BDT"})` formatting the **string** (exact), 2 decimals; a variant without the symbol for table columns
- `domain/quantity.ts`: trailing zeros trimmed, up to 6 decimals, unit code appended
- `domain/datetime.ts`: instant → `27 Sep 2026, 14:05` in the organization timezone; date+time input value ↔ instant
- `components/patterns/{money-text,datetime-text}.tsx`

## Non-goals

- a decimal or date library (none needed — `BigInt` and `Intl` are built in)

## Depends on

W-011 (timezone).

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

- `"123456.5000"` → `৳1,23,456.50`
- `"999999999999999.9999"` formats exactly (no float rounding)
- `"2.500000" × "70.0000"` = `"175.0000"`
- `2026-09-27T18:30:00Z` in `Asia/Dhaka` → `28 Sep 2026, 00:30`
- entering 28 Sep 00:30 in Dhaka sends `2026-09-27T18:30:00Z`

## Tests

Unit with fixed timezones (never the machine's).

## Manual check

`pnpm test src/domain` → pass. Later visible on every document screen.

## Risks

Machine-timezone leaks into tests — always pass the timezone explicitly.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `domain/decimal.ts` (scaled BigInt: parse/format at scale 4/6, add, compare, `lineTotal`
quantity × price rounded half-up — `"2.500000" × "70.0000" = "175.0000"`), `domain/money.ts`
(`৳1,23,456.50`: `Intl` en-IN with the narrow symbol, formatting the **string** exactly — proven on
an amount a float would round up), `domain/quantity.ts` (`2.5 kg`), `domain/datetime.ts`
(`28 Sep 2026, 00:30` in the organization's zone, built from `Intl` parts because newer locale data
writes "Sept"; date-time input ↔ instant, DST-safe; unknown zone → shown in UTC and labelled), patterns
`money-text.tsx` (currency code spelled out for screen readers) and `datetime-text.tsx`. `tsconfig`
target raised to ES2020 for BigInt literals (type-check only; Next compiles with its own targets).

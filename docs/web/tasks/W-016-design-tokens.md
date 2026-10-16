# W-016 — Design tokens and typography

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Design system

## Objective

Compact density, neutral palette with one accent, system font stack (ADR-022) — and fix the font bug.

## Context

`globals.css:10` maps `--font-sans` to itself — the loaded Geist font is never used; `next/font/google` needs internet at build time.

## Scope

- replace `next/font/google` Geist with the system font stack (no download; builds offline)
- fix `globals.css:10` (`--font-sans` referenced itself)
- compact scale: 32 px controls, 36 px table rows
- tabular figures utility for numeric columns
- semantic status tokens (neutral, info, success, warning, danger)
- remove the unused `.dark` block (dark mode deferred, ADR-021)

## Non-goals

- dark mode
- new components

## Depends on

W-005.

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

Q-15 → decided, ADR-022

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. System font stack in `globals.css` (`--font-sans` no longer points at itself); `next/font/google`
Geist removed from the root layout, so the build needs no network. The unused `.dark` token block is
gone (dark mode deferred). Semantic status tokens (neutral, info, success, warning, danger) as
background/foreground pairs — contrast computed from the OKLCH values: 6.6:1 to 8.9:1 (muted text on
white 4.7:1). `num` utility for numeric columns (tabular figures, right-aligned). Controls were already
32 px and rows 36 px; table headers made compact (36 px, small muted labels). `table.tsx` lost its
needless `"use client"`. Checked: computed `font-family` on `body` is the system stack.

# W-001 — Formatting baseline: Prettier config and one-time format

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Quality system

## Objective

Add a Prettier configuration that matches the code already written and format the repo once, so `pnpm check` can pass.

## Context

`pnpm format:check` fails on 40 files because there is no config (`existing-web-audit.md`). Every later task ends with `pnpm check`; it must be green first. Doing it alone keeps the formatting diff out of every real change.

## Scope

- `web/.prettierrc.json` (print width 110 to match existing files, double quotes, trailing commas)
- `web/.prettierignore`: `src/lib/api/schema.d.ts` (generated, already prettier-formatted by the script), `src/lib/api/openapi.json`, `pnpm-lock.yaml`, `.next`
- run `pnpm format` once
- fix the two lint warnings in `spring.test.ts:37`

## Non-goals

- any code change beyond whitespace/quotes
- adding lint rules (W-003)

## Depends on

none

## Backend endpoints

n/a — tooling only.

## Business rules

n/a — no backend behaviour involved.

## Server / client

n/a — no components change.

## Data flow

n/a.

## States

n/a.

## Security

n/a — formatting only.

## Performance

n/a.

## Accessibility

n/a.

## Files

- add `web/.prettierrc.json`, `web/.prettierignore`
- change: whitespace in ~40 files (no logic)
- change: `src/lib/server/spring.test.ts` (unused params)

## Acceptance

- `pnpm check` exits 0
- `git diff --stat` shows only formatting changes (reviewer can use `git diff -w`)

## Tests

No new tests; the existing 13 must still pass.

## Manual check

In `web/`: run `pnpm check` → it ends without errors. Open any changed file in the diff with whitespace ignored (`git diff -w`) → no logic changed.

## Risks

A big whitespace diff hides a real change — mitigated by doing nothing else in this task.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. Added `web/.prettierrc.json` (width 110, double quotes, semicolons, trailing commas)
and `.prettierignore` (generated API files, lockfile, `.next`); formatted once (23 files, whitespace
and semicolons only — the shadcn primitives gained semicolons). Fixed the two lint warnings in the
refresh test by typing the mock as `vi.fn<typeof fetch>`. `pnpm check` passes.

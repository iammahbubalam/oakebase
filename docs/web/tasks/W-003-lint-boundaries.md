# W-003 — Enforce the folder boundaries with ESLint

## Status
BLOCKED

## System
Application architecture

## Objective
Make wrong imports fail `pnpm lint`: layer direction, feature entry points, feature direction, cycles, `fetch` outside the data layer, `"use client"` in pages/layouts, `dangerouslySetInnerHTML`.

## Context
Rules B1–B3, C3, D1, F6 are `[todo: lint]`. "If an engineer has to remember 40 rules, the architecture is not doing enough work."

## Scope
- `import/no-restricted-paths` zones for `components/ui`, `components/*`, `domain`, `lib`, `data`, `features/<x>` (per `folder-structure.md`)
- `no-restricted-imports` pattern `@/features/*/*` (only `index`/`server` entry points from outside a feature)
- `import/no-cycle`
- `no-restricted-syntax`: `fetch(` outside `data/**` and `lib/session/**`; the `"use client"` directive in `page.tsx`/`layout.tsx`
- `react/no-danger`
- a tiny fixture test file per rule proving it fires (kept under `web/test/lint-fixtures/`, excluded from the build)

## Non-goals
- a custom ESLint plugin
- a new dependency (unless Q-04 chooses one)

## Depends on
W-002 (rules are written for the target layout); **Q-04** (mechanism).

## Backend endpoints
n/a.

## Business rules
Mirrors `CLAUDE.md`'s module direction for features: sales → customer/catalog/inventory/organization; purchasing → supplier/catalog/inventory/organization; never sales ↔ purchasing.

## Server / client
Adds the lint guard for C3 (no client pages/layouts).

## Data flow
Adds the lint guard for D1 (no `fetch` in components).

## States
n/a.

## Security
`react/no-danger` guards F6.

## Performance
Lint time grows slightly (`import/no-cycle` is the slow one); measure before/after.

## Accessibility
n/a (jsx-a11y already active via eslint-config-next).

## Files
- change `web/eslint.config.mjs`
- add `web/test/lint-fixtures/*`
- update `rules.md` tags `[todo: lint]` → `[lint]` for the rules now enforced

## Acceptance
- each fixture produces exactly its expected error
- `pnpm lint` passes on the real code
- `rules.md` tags updated honestly

## Tests
A small script (`pnpm lint:fixtures`) runs ESLint on the fixtures and asserts the expected rule ids fire.

## Manual check
In `web/`, add `import { x } from "@/features/catalog/server/products"` to `components/ui/button.tsx`, run `pnpm lint` → an error naming the boundary. Undo the change → `pnpm lint` passes.

## Risks
Over-strict zones block legitimate imports — start with the documented arrows only; widen by ADR, not by disabling rules.

## Open questions
Q-04

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

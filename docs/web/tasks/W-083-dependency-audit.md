# W-083 — Dependency audit gate

## Status

REVIEW

## System

Quality system

## Objective

Know about vulnerable dependencies before they ship.

## Context

Rule K2.

## Scope

- `pnpm audit --prod --audit-level=high` as `pnpm audit:check`
- document the triage rule (fix, pin, or accept with an ADR)

## Non-goals

- automated update PRs (maybe later)

## Depends on

W-001.

## Backend endpoints

n/a.

## Business rules

n/a.

## Server / client

n/a.

## Data flow

n/a.

## States

n/a.

## Security

This task is the control.

## Performance

n/a.

## Accessibility

n/a.

## Files

- change `package.json`
- change `docs/web/architecture/dependencies.md`

## Acceptance

- command runs locally and reports clearly

## Tests

n/a.

## Manual check

`pnpm audit:check` → output and exit code.

## Risks

none

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

—

## Completion notes (plan F10, 2026-10-11)

`pnpm audit:check` = `pnpm audit --prod --audit-level=high`. First run found real problems: Next 16.3.6 (SSRF in image optimization, cache poisoning, 4 advisories) and two high transitive ones (`sharp`, `source-map-js`). Fixed: Next and eslint-config-next to 16.3.8, `overrides` for the two transitive packages in `pnpm-workspace.yaml`; audit is clean. Triage rule: fix by upgrading; if no fix exists pin or override with the reason in a comment; accept a finding only with an ADR.

# W-003b — Area/object structure, manifests, generator, and the remaining lint rules

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Application architecture

## Objective

Make adding a feature mechanical and hard to get wrong: every business object has the same file
shape, a generator writes it, each area registers its own menu, and the 13 structure rules the
owner approved fail the build when broken.

## Context

Owner asked for "a very robust, modular, easily feature-implementable, maintainable folder
structure" (2026-09-28). The structure was presented (area → object, manifests, generator, 13
rules) and approved ("ok") before any code. `folder-structure.md` is the authoritative description.

## Scope

- `features/<area>/<object>/` fixed shape; `features/<area>/{manifest,index,server}.ts`;
  `features/registry.ts`
- `components/layout` → `components/shell` (+ `menu.ts`: menu types and icon map); the shell
  receives the menu as props and never imports areas
- `data/api/{schema.d.ts,openapi.json}` → `src/generated/`; workspace provider → `data/session/`;
  login form → `features/identity/session/`; home shortcuts → `features/organization/home/`;
  `nav.ts` replaced by nine area manifests
- `web/features.config.mjs`: the area map and route root, shared by ESLint and the generator
- `web/eslint/oakebase-plugin.mjs`: seven small rules (`no-fetch`, `client-boundary`,
  `require-server-only`, `no-process-env`, `no-cookie-access`, `no-server-actions`,
  `browser-safe-entry`)
- `pnpm new:object` generator + templates + `pnpm new:object:check` in `pnpm check`
- `registry.test.ts`

## Non-goals

- the `[org]` URL segment (W-011/W-023) — `ROUTE_ROOT` moves then
- templates for loaders, queries, mutations, schemas, policies — added by the tasks that build
  what they call (W-007, W-010, W-012/W-014, W-013, W-015/W-017)
- any new dependency

## Deviation from W-003

W-003 listed "a custom ESLint plugin" as a non-goal. W-003b adds a **local** plugin file, still no
dependency (ADR-011 holds). Reason: flat-config rule options do not merge across overrides, so the
several `no-restricted-syntax` scopes W-003 used silently replaced each other as rules were added;
one rule id per rule removes that trap.

## Depends on

W-003.

## Backend endpoints

n/a. The generator reads `src/generated/openapi.json` to refuse a view the backend does not have.

## Files

- move: see Scope
- add `web/features.config.mjs`, `web/eslint/oakebase-plugin.mjs`, `web/scripts/new-object.mjs`,
  `web/scripts/templates/object/**`, `src/components/shell/menu.ts`, `src/features/registry.ts`,
  `src/features/registry.test.ts`, `src/features/*/manifest.ts` (9)
- change `eslint.config.mjs`, `scripts/lint-fixtures.mjs`, `scripts/gen-api.mjs`,
  `scripts/api-inventory.py`, `.prettierignore`, `package.json`, the moved files' importers
- change `docs/web/architecture/{folder-structure,rules,coding-standards,data-flow,auth-and-permissions,api-inventory}.md`,
  paths in 14 task files

## Acceptance

- every rule of the 13 has a fixture that fires, and switching the rule off fails its fixtures
- `pnpm new:object` refuses unknown areas, unknown views, views without `id`, non-kebab names and
  existing files; its output passes lint, types, its own test and format
- the app behaves exactly as before for the user

## Tests

`pnpm lint:fixtures` (33 cases, fails if a plugin rule has none), `pnpm new:object:check`,
`registry.test.ts` (4).

## Manual check

In `web/`:

1. `pnpm new:object catalog/categories --view CategoryView --dry-run` → lists 7 files + `catalog/index.ts`, writes nothing.
2. `pnpm new:object catalog/categories --view CategoryVew` → "no schema …"; `pnpm new:object billing/x --view CategoryView` → "unknown area …".
3. Add `import { cookies } from "next/headers";` to any file under `src/features/`, run `pnpm lint` →
   `oakebase/no-cookie-access`. Undo.
4. Delete the `"use client"` line from `src/components/shell/sidebar.client.tsx`, run `pnpm lint` →
   `oakebase/client-boundary`. Undo.
5. `pnpm dev`, sign in: the sidebar and home cards show every area as before; _Products_ opens the
   "Coming soon" placeholder.

## Definition of done

`pnpm check` and `pnpm build` pass · self-review against `rules.md` · task file, tracker,
`PROGRESS.md`, change log updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. Built as presented. Findings while building:

- The new `client-boundary` rule caught `data/query/use-cursor-list.ts` carrying `"use client"`
  without being a client component; hooks need no directive, so it was removed.
- Mutation testing the generator found two real gaps, both fixed: an `error.tsx` without
  `"use client"` passed lint (Next only fails at build) — the rule now requires it; and a failing
  self-test exited before cleanup, leaving the probe object behind — cleanup now runs first.
- Next 16.3 passes `retry` (not `reset`) to `error.tsx`; the template follows the bundled docs.
- `new:object:check` adds ~10 s to `pnpm check` (≈32 s total), mostly `tsc`.
  Checked: `pnpm check` ✓, `pnpm build` ✓, curl smoke (redirect, login, cookies, `/me`, placeholder,
  404, cross-origin 403, logout 204 → 401) and a headless-browser check (11 sidebar entries, 10 home
  cards, Products opens its placeholder) against the backend on the throwaway DB `oakebase_web_fe`.

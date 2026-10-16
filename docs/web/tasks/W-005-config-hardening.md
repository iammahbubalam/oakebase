# W-005 — Configuration hardening and dependency cleanup

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Reliability & security

## Objective

Tighten `next.config.ts` and `tsconfig.json`, add baseline security headers, and fix the dependency list.

## Context

Audit: no `typedRoutes`, no `poweredByHeader: false`, no security headers; `next-themes` unused; `shadcn` CLI in runtime dependencies; `allowJs` unneeded.

## Scope

- `typedRoutes: true` (stable in Next 16: links become type-checked)
- `poweredByHeader: false`
- `headers()`: `X-Content-Type-Options`, `Referrer-Policy`, `X-Frame-Options: DENY`, `Permissions-Policy` (`security.md`)
- `tsconfig`: add `noUncheckedIndexedAccess`, remove `allowJs`; fix the type errors this reveals
- remove `next-themes` (update `sonner.tsx`)
- move `shadcn` to devDependencies
- record ADR-006 (React Compiler) once the owner answers

## Non-goals

- CSP (W-079)
- choosing a font (W-016)

## Depends on

W-002.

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

Baseline headers on every response; clickjacking blocked.

## Performance

Removing `next-themes` shrinks the toaster bundle slightly; measure with the W-077 script if it exists, otherwise note build output.

## Accessibility

n/a.

## Files

- change `next.config.ts`, `tsconfig.json`, `package.json`, `pnpm-lock.yaml`, `src/components/ui/sonner.tsx`
- files that fail `noUncheckedIndexedAccess`

## Acceptance

- `curl -sI http://localhost:3000/login` shows the four headers and no `X-Powered-By`
- `pnpm check` + build pass

## Tests

A unit test is not the right level; the curl check is part of the manual check.

## Manual check

`pnpm build && pnpm start`, then `curl -sI http://localhost:3000/login` → `x-content-type-options: nosniff`, `referrer-policy`, `x-frame-options: DENY`, `permissions-policy`; no `x-powered-by`. Sign in still works; toasts still show.

## Risks

`typedRoutes` may flag the placeholder catch-all links in `nav.ts` — fix by typing the list, not by casting.

## Open questions

ADR-006 (React Compiler) is PROPOSED in `decisions.md`.

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `next.config.ts`: `typedRoutes`, `poweredByHeader: false`, the four baseline headers
on every route (`Permissions-Policy` also turns off payment and USB). `tsconfig`:
`noUncheckedIndexedAccess` on. **`allowJs` stays**: `next build` re-adds it on its own, and
`registry.test.ts` imports `features.config.mjs`. `next-themes` removed (the toaster is light-only
until dark mode exists); the `shadcn` CLI moved to devDependencies. `typedRoutes` flagged the menu
hrefs and the login redirect: menu entries are now built with `menuEntry()`, which checks each href
against the real routes at compile time (a bad href is a type error, proven); `safeNext` returns a
`Route` after its check. ADR-006 was already accepted. Checked: `curl -sI /login` shows the four
headers and no `X-Powered-By` (production build).

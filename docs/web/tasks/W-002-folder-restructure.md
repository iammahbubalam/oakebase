# W-002 — Move the scaffold into the approved folder layout (moves only)

## Status
BLOCKED

## System
Application architecture

## Objective
Put every existing file where `folder-structure.md` says it belongs, with no behaviour change, so later tasks start from the target layout.

## Context
The scaffold uses `lib/api`, `lib/server`, `lib/session`, `components/app-shell`, `components/states`. Moving first, alone, makes each later diff small and readable.

## Scope
- `lib/server/{config,origin,session,spring}.ts` → `lib/session/…`
- `lib/api/{client,errors,use-cursor-list}.ts`, `schema.d.ts`, `openapi.json` → `data/api/…`, `data/query/…`
- `lib/safe-next.ts` → `lib/url/`
- `lib/utils.ts` → `lib/cn.ts` (update `components.json` aliases)
- `components/app-shell/*` → `components/layout/`
- `components/states/states.tsx` → `components/patterns/{empty-state,error-state,page-header}.tsx`
- `lib/nav.ts` → `components/layout/nav.ts`
- `login-form.tsx` → `login-form.client.tsx` (if Q-03 picks `*.client.tsx`)
- update `scripts/gen-api.mjs` paths
- delete the empty `app/(app)/catalog/products/` folder

## Non-goals
- changing what any file does
- the server-first rework (W-009 onwards)
- lint rules (W-003)

## Depends on
W-001 (clean formatting baseline); **owner approval of `folder-structure.md` — Q-03**.

## Backend endpoints
n/a.

## Business rules
n/a.

## Server / client
Unchanged — pure moves. (`"use client"` files keep their directive.)

## Data flow
Unchanged.

## States
Unchanged.

## Security
`server-only` imports must stay at the top of every moved server file — checked by `pnpm build`.

## Performance
n/a.

## Accessibility
n/a.

## Files
- ~25 moves as listed in Scope
- `components.json`, `scripts/gen-api.mjs`, `tsconfig.json` only if a path alias changes

## Acceptance
- `pnpm check`, `pnpm gen:api:check`, `pnpm build` pass
- the app behaves exactly as before (login, shell, placeholders)
- no file left in `lib/api`, `lib/server`, `components/app-shell`, `components/states`

## Tests
Existing tests move with their files and pass.

## Manual check
Start backend (`POSTGRES_DB=oakebase_web make run`) and `pnpm dev`. Open http://localhost:3000 → redirected to `/login` → sign in → the sidebar and home cards look as before → click *Sales* → "Coming soon" → *Sign out* → back at `/login`.

## Risks
Git may show moves as delete+add; reviewer uses `git diff -M`.

## Open questions
Q-03

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

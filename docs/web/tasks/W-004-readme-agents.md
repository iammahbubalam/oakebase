# W-004 — README and AGENTS.md: how to run, where things go

## Status
BACKLOG

## System
Application architecture

## Objective
Replace the create-next-app README with Oakebase instructions and add project conventions to `AGENTS.md` (keeping Next.js's generated block).

## Context
`web/README.md` still says `npm run dev` and Vercel; a new engineer (or AI helper) has no pointer to `docs/web/architecture/rules.md`.

## Scope
- README: prerequisites (Node 24, pnpm via corepack, backend on the throwaway DB), commands, env vars, where docs live
- AGENTS.md: keep the `nextjs-agent-rules` block; add 10 lines pointing to `rules.md`, `folder-structure.md`, `data-flow.md`, and the "never" list (tokens in storage, fetch in components, client pages)

## Non-goals
- duplicating the architecture docs

## Depends on
W-002 (paths must be final).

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
README documents that `.env.local` is never committed.

## Performance
n/a.

## Accessibility
n/a.

## Files
- change `web/README.md`, `web/AGENTS.md`

## Acceptance
- a fresh clone can follow the README to a signed-in shell

## Tests
n/a — documentation.

## Manual check
Read `web/README.md`; follow it in a new terminal from `git clone` state (or a clean checkout) up to signing in.

## Risks
none

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

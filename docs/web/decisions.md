# Decisions (ADRs)

Each: context · options · decision · reasoning · consequences · date. Append only; a decision is
changed by a new ADR that supersedes it, never by editing history. Open questions live in
`open-questions.md` until the owner answers; then they become an ADR here.

ADR-001 … ADR-005 were taken on 2026-09-26 before the design review and are carried over from the
old `PROGRESS.md` decision log. They are tool choices the owner made; they are **not** approval of
the scaffold's design (MASTER_PROMPT §0.1).

---

## ADR-001 — Next.js 16.3.6, App Router, TypeScript strict
- **Context:** a new web client for the Spring backend.
- **Options:** Next.js App Router · a Vite SPA · Remix.
- **Decision:** Next.js **16.3.6** (latest at the time), App Router, React 19, TypeScript `strict`.
- **Reasoning:** owner's choice; server rendering and a server-side BFF in one framework.
- **Consequences:** Next 16 is newer than most training data — read `web/node_modules/next/dist/docs/`
  before any Next.js decision (`web/AGENTS.md`). `middleware.ts` is now `proxy.ts`; `params`,
  `searchParams` and `cookies()` are async.
- **Date:** 2026-09-26 · **Status:** ACCEPTED.

## ADR-002 — Backend-for-frontend authentication with httpOnly cookies
- **Context:** the backend issues a 15-minute access token and a 30-day rotating refresh token
  bound to a device id; reuse of a refresh token revokes the whole session.
- **Options:** tokens in the browser (memory + `localStorage`) · Next.js holds the tokens.
- **Decision:** the browser talks only to the Next.js server; tokens live in httpOnly, SameSite=Lax,
  Secure (production) cookies; Next.js calls Spring with `Authorization: Bearer`.
- **Reasoning:** keeps a 30-day credential out of reach of any injected script; no CORS needed.
- **Consequences:** every browser call goes through Next.js (the `/api/backend` proxy); CSRF on our
  own routes is handled by SameSite + an Origin check; where refresh happens becomes a design
  question (Q-02).
- **Date:** 2026-09-26 · **Status:** ACCEPTED.

## ADR-003 — shadcn/ui on Base UI + Tailwind CSS 4
- **Context:** need accessible primitives without a heavy component library.
- **Options:** shadcn/ui · MUI · Mantine · hand-built.
- **Decision:** shadcn/ui (preset `base-nova`, primitives from `@base-ui/react`) + Tailwind 4.
- **Reasoning:** owner's choice; components are copied into the repo — owned code, not a dependency
  to fight.
- **Consequences:** primitives are reviewed like our own code; new ones are added with
  `pnpm dlx shadcn add` when a task needs them.
- **Date:** 2026-09-26 · **Status:** ACCEPTED.

## ADR-004 — pnpm via corepack
- **Decision:** pnpm (lockfile committed; `packageManager: pnpm@12.6.0`).
- **Reasoning:** owner's choice; strict dependency tree.
- **Date:** 2026-09-26 · **Status:** ACCEPTED.

## ADR-005 — Web documentation separate from core documentation
- **Decision:** `docs/web/` with its own PROGRESS, BACKLOG, decisions, questions and tasks.
- **Reasoning:** owner's choice; the two tracks move at different speeds, in separate chats.
- **Date:** 2026-09-26 · **Status:** ACCEPTED.

## ADR-006 — React Compiler on (PROPOSED)
- **Context:** the scaffold enabled `reactCompiler: true` with `babel-plugin-react-compiler` without
  review (`next.config.ts:5`).
- **Options:** keep · turn off and memoize by hand when measured.
- **Proposal:** keep. It is a stable, documented option in Next 16 (`reactCompiler.md`) that makes
  most hand-written `useMemo`/`useCallback` unnecessary (rule I2); cost is slightly slower builds.
- **Date:** 2026-09-27 · **Status:** PROPOSED — owner to accept or reject.

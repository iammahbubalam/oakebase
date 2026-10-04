<!-- BEGIN:nextjs-agent-rules -->

# This is NOT the Next.js you know

This version has breaking changes — APIs, conventions, and file structure may all differ from your training data. Read the relevant guide in `node_modules/next/dist/docs/` (resolved from this file's directory; in monorepos the `next` package may not be visible from the repo root) before writing any code. Heed deprecation notices.

This block is written and re-added by `next dev` — verify at `node_modules/next/dist/server/lib/generate-agent-files.js`. Removing it from a diff only re-creates the uncommitted change; committing it with your work keeps the tree clean.

<!-- END:nextjs-agent-rules -->

# Oakebase web — for AI helpers

**Start at `../docs/web/HANDBOOK.md`** — the single entry point: what the product is, how to run
it, how we work, the code's shape, recipes for every kind of screen, quality gates and known traps.
Then `../docs/shared/BOARD.md` (backend ⇄ frontend channel — act on threads addressed to
`frontend`), then `../docs/web/PROGRESS.md` (what is next). Rules: `../docs/web/architecture/coding-standards.md`;
components and configuration: `../docs/web/architecture/component-design.md`.

- Plan first and wait for the owner's approval; one task at a time. Never commit unasked, and no
  AI attribution in commit messages. Edit only `web/`, `docs/web/`, `docs/shared/`.
- A new screen starts with `pnpm new:object <area>/<object> --view <XxxView>`, never by copying.
- Use the shared building blocks (catalog in `component-design.md` §5) instead of writing the thing again.
- Never: tokens or session data in browser storage · `fetch()` in components · a Client Component
  page or layout · `"use server"` · `process.env` outside `src/lib/config` · hand edits in
  `src/generated/` · `Number()` maths on money. The lint catches most of these; do not disable a
  rule to get past it.
- Backend missing something → a thread in `../docs/shared/`, never fake data.
- `pnpm check`, `pnpm build` and `pnpm e2e` must pass before anything is called done; the owner verifies by hand.

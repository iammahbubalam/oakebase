<!-- BEGIN:nextjs-agent-rules -->

# This is NOT the Next.js you know

This version has breaking changes — APIs, conventions, and file structure may all differ from your training data. Read the relevant guide in `node_modules/next/dist/docs/` (resolved from this file's directory; in monorepos the `next` package may not be visible from the repo root) before writing any code. Heed deprecation notices.

This block is written and re-added by `next dev` — verify at `node_modules/next/dist/server/lib/generate-agent-files.js`. Removing it from a diff only re-creates the uncommitted change; committing it with your work keeps the tree clean.

<!-- END:nextjs-agent-rules -->

# Oakebase web — for AI helpers

Read `../docs/web/PROGRESS.md` (what is next) and `../docs/web/architecture/rules.md` (the rules)
before any change. Where code goes: `../docs/web/architecture/folder-structure.md`; how data moves:
`../docs/web/architecture/data-flow.md`.

- Plan first and wait for the owner's approval; one task at a time. Never commit unasked, and no
  AI attribution in commit messages.
- A new screen starts with `pnpm new:object <area>/<object> --view <XxxView>`, never by copying.
- Never: tokens or session data in browser storage · `fetch()` in components · a Client Component
  page or layout · `"use server"` · `process.env` outside `src/lib/config` · hand edits in
  `src/generated/`. The lint catches most of these; do not disable a rule to get past it.
- `pnpm check` must pass before anything is called done; the owner verifies by hand.

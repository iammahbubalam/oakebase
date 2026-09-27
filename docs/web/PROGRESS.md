# Oakebase Web — Progress

**Read this first every session that touches `web/`.** The process is `docs/web/MASTER_PROMPT.md`;
the rules are `docs/web/architecture/rules.md`; the work is `docs/web/tasks/master-tracker.md`.
The backend has its own checkpoint (`docs/core/PROGRESS.md`) and its own chat.

| | |
|---|---|
| Current phase | **Phase 1 — audit and design: documents written, waiting for the owner's review and answers.** |
| Next action | Owner answers the design questions (Q-01, Q-02, Q-03, Q-04, Q-05 first — they unblock the foundation tasks) and approves `rules.md` v1 and `folder-structure.md`. Then Phase 2 starts with **W-001** (the only READY task). |
| Last updated | 2026-09-27 |
| Blocked on | Owner decisions: `open-questions.md` Q-01 … Q-20. Backend: Q-B01 … Q-B09 (carried to the backend chat), core plans 18d/18e for 8 document lists and 5 list shapes. |
| Build | `pnpm lint` ✓ (2 warnings) · `pnpm typecheck` ✓ · `pnpm test` ✓ 13 · `pnpm gen:api:check` ✓ · `pnpm build` ✓ · **`pnpm format:check` ✗** (no Prettier config — W-001) |

## Phase status

### Phase 0 — scaffold (2026-09-26) — superseded
A scaffold (`1a161c5`) was built before its design was reviewed: Next.js 16.3.6, BFF cookie auth,
typed API client, shell, placeholder pages. The audit (`architecture/existing-web-audit.md`) keeps
the session cookies, the refresh single-flight, the typed client generation, the error type, the
shadcn primitives and the login split; it changes where data loads (server first), where the
organization lives, how permissions are checked (scope-aware), and where refresh happens.
`plans/01-scaffold.md` is kept as history.

### Phase 1 — audit and design (2026-09-27) — in review
Read the Next.js 16 docs, the backend (controllers, services, catalogs, spec §12–15) and every file
in `web/`. Regenerated the API types from the current backend (plans 18a–18c). Produced the API
inventory (175 operations, 13 gaps), the scaffold audit, 16 architecture documents, `rules.md` v1,
20 owner questions + 9 backend gaps, and 85 tasks in dependency order. No hand-written code changed.

### Phase 2 — one task at a time — not started
Starts after the owner's answers. Per task: re-read the task and its endpoints → smallest correct
change → `pnpm check`, drift check, build, browser check against the backend on the throwaway DB →
self-review → update task, tracker, this file, decisions → report with manual steps → stop servers →
propose the commit → wait.

## Where things live

| | |
|---|---|
| Process | `MASTER_PROMPT.md` |
| Rules | `architecture/rules.md` |
| Architecture | `architecture/system-design.md` (start here) and the files it links |
| Endpoints | `architecture/api-inventory.md` |
| Decisions | `decisions.md` (ADRs) |
| Questions | `open-questions.md` |
| Tasks | `tasks/master-tracker.md` + `tasks/W-NNN-*.md` |
| Deferred work | `BACKLOG.md` |
| Structural changes | `change-log.md` |

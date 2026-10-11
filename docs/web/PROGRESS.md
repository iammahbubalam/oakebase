# Oakebase Web — Progress

**Read this first every session that touches `web/`** (new to the project? `HANDBOOK.md` first). The process is `docs/web/MASTER_PROMPT.md`;
the rules are `docs/web/architecture/rules.md`; the work is `docs/web/tasks/master-tracker.md`.
The backend has its own checkpoint (`docs/core/PROGRESS.md`) and its own chat.

| | |
|---|---|
| Current phase | **Phase 2 — building, one task at a time.** Phase 1 decisions are all taken (ADR-007 … ADR-027) and the backend closed every Phase 1 gap (core plans 18 and 19). |
| Next action | **Plan F (`plans/F-roadmap-complete-the-app.md`) is built: F1 filter controls · F2 customer statement · F3 customer prices · F4 quick sale · F5 standing orders + due deliveries · F6 reservations · F7–F8 accounting (chart, fiscal calendar, journal, trial balance, document journal) · F9 audit log · F10 quality (JS budget, CSP, client error reporting, race tests, CI workflow, dependency audit, business-flow e2e).** Waiting on the owner's hand checks (every task above is REVIEW). Still open: F11 — unit picker on orders (ADR-036) and invoice price from the order (ADR-037, needs F-006); backend threads F-001…F-006 were answered by core plan 21 and are **adopted and RESOLVED** (contract B-001 answered); e2e journeys for users / roles / suppliers / sessions; small polish L-4…L-7. |
| Last updated | 2026-10-11 |
| Blocked on | Nothing blocks the fixes. Backend threads open in `../shared/BOARD.md`: F-001, F-002, F-003, F-005 (payment-status filter), F-006 (billed quantity) (`SessionView` has no current-session marker), F-004 (supplier statement has no opening balance). |
| Build | 2026-10-11 after F10: `pnpm check` ✓ (1123 tests, 161 files) · `pnpm build` ✓ · `pnpm budget` ✓ (82 pages) · `pnpm audit:check` ✓ · `pnpm e2e` 95 ✓ (against a stable backend jar). |

## Phase status

### Phase 0 — scaffold (2026-09-26) — superseded
A scaffold (`1a161c5`) was built before its design was reviewed: Next.js 16.3.6, BFF cookie auth,
typed API client, shell, placeholder pages. The audit (`architecture/existing-web-audit.md`) keeps
the session cookies, the refresh single-flight, the typed client generation, the error type, the
shadcn primitives and the login split; it changes where data loads (server first), where the
organization lives, how permissions are checked (scope-aware), and where refresh happens.
`plans/01-scaffold.md` is kept as history.

### Phase 1 — audit and design (2026-09-27) — done
Read the Next.js 16 docs, the backend (controllers, services, catalogs, spec §12–15) and every file
in `web/`. Regenerated the API types from the current backend (plans 18a–18c). Produced the API
inventory (175 operations, 13 gaps), the scaffold audit, 16 architecture documents, `rules.md` v1,
20 owner questions + 9 backend gaps, and 85 tasks in dependency order. No hand-written code changed.

### Phase 2 — one task at a time — started 2026-09-28
Re-synced with the backend after core plans 18/19: regenerated the client (OpenAPI 3.1, 183
operations), re-ran the runtime truth check (68 GETs, 1 626 values, one mismatch → Q-B10),
regenerated `api-inventory.md`, decided Q-01 … Q-20 (ADR-007 … ADR-027, per the owner's
"decide, don't ask" instruction), refreshed all 85 tasks. First slice built: W-001 formatting,
W-002 folder layout, W-003 lint-enforced boundaries, W-003b area/object structure with
manifests and the `pnpm new:object` generator (owner-approved design), W-084 inventory generator,
W-004 README and AGENTS.md; then the foundation W-005 → W-011: config and headers, error model,
server API client, proxy hardening, one refresh point in `proxy.ts`, server session + `can()`, the
organization in the URL; then the data layer W-012 → W-015: query client + hydration, mutation
helper with intent keys, cursor lists, URL state; then design tokens, status badges, load-more
footer, route states, the rest of the shell, and **the Products feature — list, detail, create, edit, archive/activate, unit conversions, price**
(with form fields, backend field errors, confirm dialog and exact money/quantity/date formatting). Per task: re-read the task and its endpoints → smallest correct
change → `pnpm check`, drift check, build, browser check against the backend on the throwaway DB →
self-review → update task, tracker, this file, decisions → report with manual steps → stop servers →
propose the commit → wait.

## Where things live

| | |
|---|---|
| Latest audit | `audit-2026-10-10.md` |
| **Start here** | `HANDBOOK.md` — onboarding, run, workflow, recipes, traps |
| Backend ⇄ frontend channel | `../shared/BOARD.md` (protocol `../shared/README.md`) |
| Process | `MASTER_PROMPT.md` |
| Component design + building-block catalog | `architecture/component-design.md` |
| Rules | `architecture/rules.md` |
| Architecture | `architecture/system-design.md` (start here) and the files it links |
| Endpoints | `architecture/api-inventory.md` |
| Decisions | `decisions.md` (ADRs) |
| Questions | `open-questions.md` |
| Tasks | `tasks/master-tracker.md` + `tasks/W-NNN-*.md` |
| Deferred work | `BACKLOG.md` |
| Structural changes | `change-log.md` |

# Oakebase Web — Progress

**Read this first every session that touches `web/`** (new to the project? `HANDBOOK.md` first). The process is `docs/web/MASTER_PROMPT.md`;
the rules are `docs/web/architecture/rules.md`; the work is `docs/web/tasks/master-tracker.md`.
The backend has its own checkpoint (`docs/core/PROGRESS.md`) and its own chat.

| | |
|---|---|
| Current phase | **Phase 2 — building, one task at a time.** Phase 1 decisions are all taken (ADR-007 … ADR-027) and the backend closed every Phase 1 gap (core plans 18 and 19). |
| Next action | **Audit 2026-10-10 (`audit-2026-10-10.md`) found the business-document work is not what the tracker said** — 11 tasks (W-049, W-050, W-052 … W-057, W-060 … W-062) set back to IN_PROGRESS. Customers, suppliers, users, roles, batches and adjustments hold up. **Slices A, B, C, D1, D2, D3, D4 and D5 are done** (audit §13–15: sales commands, movement ledger, error states; exact decimals, organization-time defaults, formatted money/dates; warehouse-scope permissions, complete pickers). D1 built the purchase order and goods receipt screens (W-054, W-055 → REVIEW). D2 completed the purchase chain (order → receive → invoice → pay, W-056/W-057 → REVIEW). D3 added sales order creation and pricing (W-062 → REVIEW). D4 added deliveries and the Sales hub; D5 added sales invoices and customer receipts (W-064, W-065 → REVIEW) — **the purchase and sales chains are both complete in the UI**. Next: the goods-receipt reversal link (P-50), list filter controls, e2e for users/roles/suppliers/sessions, then quick sale (W-066), customer prices (W-067), templates (W-068), customer statement (W-069) and accounting (W-071…) (receive goods → create PO → invoice/payment pickers → sales order create) (business time, decimal maths), then scope/pickers, then the missing screens (receive goods → create PO → invoice/payment pickers → sales order create). Do not start W-063 before the sales order create screen (Slice D). |
| Last updated | 2026-10-11 |
| Blocked on | Nothing blocks the fixes. Backend threads open in `../shared/BOARD.md`: F-001, F-002, F-003 (`SessionView` has no current-session marker), F-004 (supplier statement has no opening balance). |
| Build | 2026-10-11 after D5: `pnpm check` ✓ (679 tests) · `pnpm build` ✓ · `pnpm e2e` 49 ✓. |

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

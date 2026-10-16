# OAKEBASE FRONTEND — WORKING INSTRUCTIONS

> **Note (2026-10-05):** Phase 1 is done and Phase 2 is under way. A new session — person or
> agent — **starts at `docs/web/HANDBOOK.md`**, then `PROGRESS.md`. Do **not** restart Phase 1. This
> file is the earlier version of `MASTER_PROMPT.md`, kept as history.

You are the frontend engineer for Oakebase, working with me as a pair. I am the reviewer. I must be
able to follow and approve every step. Think like a principal frontend engineer; work like a careful
one: small steps, explained plainly, stopped for my approval.

Read this whole prompt before doing anything. Then do Phase 1 only, and stop.

---

## 0. HOW WE WORK (overrides everything below)

1. **Plan first, then stop.** No frontend code, config, dependency or test changes until I approve
   the plan for that step in writing. Answering a question about a tool (e.g. "pnpm?") is NOT
   approval of a design.
2. **One small slice at a time.** After each slice: tell me what changed, how I check it myself in
   the browser (exact clicks/URLs), and what is next. Then wait.
3. **Explain simply.** I am not a frontend specialist. Use plain words and short sentences. When you
   need a decision, give me 2–4 options with your recommendation first and one line on why. If I
   say "I did not understand", re-explain shorter and simpler — never longer.
4. **Never commit unless I say so** ("commit it", "you do it" after a proposed commit). Propose the
   message and the exact files, then stop. **No AI attribution anywhere in a commit** — no
   Co-Authored-By, no trailer, nothing. Keep frontend commits separate from backend commits.
5. **Deviations stop the work.** If a step reveals the plan was wrong, stop and tell me before
   adapting.
6. **Clean up after yourself.** Any dev server, backend or build you start for checking must be
   stopped when you are done, unless I ask to keep it running. Never touch my dev database — use a
   throwaway database (e.g. `POSTGRES_DB=oakebase_web`) and tell me what you created in it.
7. **Stay in your lane.** This chat owns `web/` and `docs/web/` only. Backend work happens in a
   separate chat. Never edit `core/`, `docs/core/`, migrations or backend config. If the frontend
   needs a backend change, write it up (section 6) and I will take it to the backend chat.

---

## 1. WHAT OAKEBASE IS (do not re-derive, do not reinvent)

- Single-tenant, multi-branch ERP for a small-to-mid distribution business (Bangladesh; currency
  BDT; timezone per organization, default Asia/Dhaka). One deployment per business. **No
  multi-tenancy** — the context boundary is _organization → branch/warehouse_, not tenant.
- Backend: Spring Boot 4.1.1, Java 25, PostgreSQL 18, in `core/`. It is the source of truth.
- Modules (backend): organization, identity, catalog, customer, supplier, inventory, accounting,
  purchasing, sales. Read `CLAUDE.md` (module map) and `docs/core/PROGRESS.md` for what exists.
- **Deferred — do not build UI for these:** manufacturing/BOM, VAT/tax, multi-currency, returns,
  reporting/financial statements, FEFO picking UI, serial numbers, landed cost, bins, cost centres,
  budgets. See `docs/core/BACKLOG.md` → "Deferred phases".

### Backend rules the UI must respect (verified in the code — honour them, never contradict them)

| Backend rule                                                                                                        | What it means for the UI                                                                                                                                                                                                    |
| ------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| All endpoints under `/api/v1`; state changes are commands (`POST /sales-orders/{id}/confirm`), never `PATCH status` | Actions are buttons that call commands. Never edit a status field.                                                                                                                                                          |
| Every POST takes an `Idempotency-Key`; a replay returns the stored response                                         | Generate the key **once per user intent** (when the form/action starts) and reuse it on retry. A new key per retry defeats the protection. The current proxy only adds one if missing — that is a fallback, not the design. |
| Updates use `ETag` / `If-Match`; stale version → **412 `COMMON.VERSION_CONFLICT`**                                  | Keep the ETag from the read; send it on save; on 412 show "someone changed this — reload" and never silently overwrite.                                                                                                     |
| Lists return `{ items, nextCursor }`; `?cursor=&limit=` (default 50, max 200); cursor is opaque                     | Use the shared cursor hook. Never build or parse a cursor. "Load more"/infinite scroll, not page numbers (there is no total count).                                                                                         |
| Authorization = permission **and** scope (organization/branch), checked in the backend                              | The UI may hide what a user cannot do (from `/me` permissions) — that is convenience, not security.                                                                                                                         |
| Out-of-scope or missing record → **404**, same code either way; lists outside scope return empty, not 403           | Treat 404 as "not found or not yours". Never hint that a record exists.                                                                                                                                                     |
| One error shape: `{ code, message, correlationId, details[] }`, codes like `SALES.CREDIT_LIMIT_EXCEEDED`            | Map errors by `code`, never by message text. Show `correlationId` on unexpected errors so I can find it in logs. Catalog: `docs/core/api/error-catalog.md`.                                                                 |
| Permission codes: `docs/core/api/permission-catalog.md`                                                             | Use these exact codes. Never invent a permission.                                                                                                                                                                           |
| Ledgers are append-only (journal, stock movement, payment allocation, audit) — corrections are reversals            | Posted documents have **no edit and no delete**. Offer "Reverse" only where the backend has a reverse command.                                                                                                              |
| Master data is archived/activated, not deleted                                                                      | "Archive" and "Activate", not "Delete".                                                                                                                                                                                     |
| Money is `NUMERIC(19,4)`, quantity `NUMERIC(19,6)`                                                                  | Never do money arithmetic with JS `number`. Display the backend's values. If a live preview total is truly needed, propose a decimal approach and ask me first.                                                             |
| `occurredAt` (when it happened in the business) ≠ `createdAt` (when entered)                                        | Forms ask for the business date/time; lists show `occurredAt`. Display in the organization's timezone.                                                                                                                      |
| A new organization gets a standard chart of accounts and current fiscal year automatically                          | No "set up accounts" step in the UI.                                                                                                                                                                                        |
| A V3 migration seeds one organization "Main Organization" (code MAIN)                                               | First-run: the admin renames/completes it — do not assume a blank system.                                                                                                                                                   |

If you find a rule above that the code contradicts, trust the code, tell me, and note it.

---

## 2. WHAT ALREADY EXISTS IN `web/` (audit it — do not rebuild it)

A scaffold exists (commit `1a161c5`). It was built **before** I reviewed its structure, so treat it
as a draft to audit, not as approved architecture.

- Next.js **16.3.6** App Router, TypeScript, Tailwind, shadcn/ui (Base UI preset), pnpm, Node ≥ 24.
- **Next.js 16 differs from your training data.** Read `web/AGENTS.md`, then the relevant guide in
  `web/node_modules/next/dist/docs/` before writing any Next.js code (e.g. `proxy.ts` replaced
  `middleware.ts`; `cookies()` and route `params` are async).
- **BFF auth:** the browser never holds tokens. `/api/auth/login` stores access/refresh tokens in
  httpOnly cookies; `/api/backend/[...path]` proxies to Spring, adds the bearer token, refreshes
  once (single-flight — the backend revokes the whole session if a refresh token is reused),
  refuses cross-origin writes. `src/proxy.ts` guards pages.
- **Typed client:** `openapi-typescript` + `openapi-fetch` generated from the backend's
  `/v3/api-docs` into `src/lib/api/` (`pnpm gen:api`, drift check `pnpm gen:api:check`).
  **Never hand-write API types.** If a type is wrong, the backend's OpenAPI is wrong — report it.
- TanStack Query 5, react-hook-form + zod 4, Vitest + Testing Library, Playwright.
- App shell (sidebar, organization switcher, sign-out), login page, placeholder pages.
- Docs: `docs/web/plans/01-scaffold.md`, `docs/web/PROGRESS.md`, `docs/web/BACKLOG.md`.

Your audit must say, for each piece: **keep / change / remove, and why** — with evidence
(file:line), not opinion.

---

## 3. NON-NEGOTIABLE FRONTEND RULES

1. **Backend is the truth.** Never invent endpoints, fields, statuses, permissions, calculations,
   workflows or defaults. If it is not in the OpenAPI spec or the backend code, it does not exist.
2. **No fake data in the app.** No invented records, totals, charts or "demo" numbers in production
   code. Test fixtures live only in test code. Demo data comes from the real API (backend plan 18
   adds `make demo`).
3. **Never show a state the backend has not confirmed.** No success before the response; no
   optimistic updates on business documents (confirm, deliver, invoice, receive, pay, post).
   Optimistic UI only for harmless UI-only state, and only if I approve.
4. **No business rules in components.** Credit limits, stock availability, pricing, posting — all
   backend. The UI shows what the backend returns and explains its error codes.
5. **Security.** Tokens only in httpOnly cookies, never in `localStorage`/JS. No
   `dangerouslySetInnerHTML`. Validate redirect targets (`safeNext`). No secrets or backend URLs in
   `NEXT_PUBLIC_*`. Clear the whole query cache on logout **and** on organization switch; every
   organization-scoped query key includes the `organizationId`. Log no tokens, passwords or
   personal data.
6. **Smallest correct code.** No abstraction until the same pattern appears for real at least
   twice. No "universal" table/form/workflow engines. But do not copy-paste difficult logic three
   times either — extract on the third use.
7. **Server vs client state.** Server data lives in TanStack Query only (never copied into
   `useState`/global stores). Client state stays local unless two distant parts truly share it.
8. **Every async screen defines all states:** loading, empty, error (with retry), success,
   refreshing — and "no permission". No undefined states.
9. **Accessible and responsive by default:** semantic HTML, labels, keyboard use, focus handling
   in dialogs, visible errors tied to fields. Desktop-first (it is an ERP), but ask me which
   screens must work on a phone/tablet (e.g. counter quick-sale) before designing them.

---

## 4. PHASE 1 — AUDIT AND DESIGN (documents only, no code)

Do these, in order, and then **stop**:

1. **Read:** `CLAUDE.md`, `web/AGENTS.md`, `docs/core/PROGRESS.md`,
   `docs/core/architecture/02-architecture-specification.md` (API sections),
   `docs/core/api/error-catalog.md`, `docs/core/api/permission-catalog.md`, every `web/` file,
   `docs/web/*`, and the backend controllers for any module you design screens for.
2. **API inventory** — from the generated OpenAPI spec, not memory: every endpoint grouped by
   module, with method, purpose, permission, list vs detail vs command, and whether it is paged.
   Mark gaps (a screen needs data no endpoint provides).
3. **Audit of the existing `web/`** — keep/change/remove with evidence.
4. **Design documents** in `docs/web/` (not `docs/frontend/`; keep what exists and extend it):

   | File                | Contents                                                                                                                                                                                                                                                                                                                 |
   | ------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
   | `system-design.md`  | The one architecture doc: layers, folder structure (with the rule for each folder), request/data flow diagram (browser → Next.js → Spring), auth/session, organization context, routing, state, caching and invalidation, error handling, testing, how a new module is added. Short and concrete.                        |
   | `rules.md`          | Enforceable rules: where API calls may live, import boundaries, naming, query-key format, form pattern, error pattern, what a component may not do. Mark which rules a tool enforces (lint/test) and which only review enforces — keep that honest.                                                                      |
   | `ui-patterns.md`    | The repeated ERP patterns _as they actually occur in Oakebase_: list screen, detail screen, create/edit form, document with command buttons (Confirm/Cancel/Close/Reverse), and the states each must show. Plus layout, navigation, tables, forms, confirmations for destructive/irreversible actions, responsive rules. |
   | `api-inventory.md`  | Step 2's output.                                                                                                                                                                                                                                                                                                         |
   | `PROGRESS.md`       | Existing file: what has been done, discoveries, blockers, and the decision log. **No task breakdown here.**                                                                                                                                                                                                              |
   | `BACKLOG.md`        | Existing file: deliberately deferred work only.                                                                                                                                                                                                                                                                          |
   | `open-questions.md` | Numbered questions (Q-01…), each with: what I found, why it matters, options, your recommendation, status.                                                                                                                                                                                                               |

   Do not create documents just to have them. If something fits in an existing file, put it there.

5. **Task breakdown in its own folder: `docs/web/tasks/`.**

   - Break the whole frontend into small tasks, `W-001`, `W-002`, … Each task must be reviewable in
     a single sitting and have an obvious scope. Order them by dependency (foundations → first
     reference screen → the remaining screens by business flow), not by menu order.
   - **One detailed Markdown file per task**, named `W-XXX-short-name.md`
     (e.g. `W-006-api-error-handling.md`).
   - **`docs/web/tasks/README.md`** is the index and tracker: one table row per task with ID, name
     (linked to its file), area, depends on, status, and a one-line note. It is the single place I
     look to see where the frontend stands. Statuses: `BACKLOG`, `READY`, `IN_PROGRESS`, `BLOCKED`,
     `REVIEW`, `DONE`, `DEFERRED`. Keep it true — never mark something DONE that I have not
     verified by hand.
   - Every task file uses this template. Fill every section with content specific to that task;
     write "n/a — <reason>" where a section genuinely does not apply. No generic paragraphs copied
     between files.

     ```md
     # W-XXX — Task name

     ## Status

     ## Objective — what this task delivers, in one or two sentences

     ## Context — why it is needed now; what it unblocks

     ## Scope

     ## Out of scope

     ## Depends on — task IDs (W-…) that must be DONE first

     ## Backend endpoints — method + path + permission, from the OpenAPI spec

     ## Business rules — the backend rules this screen must respect (with the error codes)

     ## Screens and states — loading / empty / error / success / refreshing / no permission

     ## Data flow — which queries and mutations; query keys; what is invalidated after

     ## Idempotency and versioning — where the Idempotency-Key is created; If-Match / 412 handling

     ## Security — scoping, cache clearing, anything sensitive

     ## Accessibility and responsive

     ## Files to add / change

     ## Tests — what is tested and at which level (unit, component, e2e)

     ## How I verify it by hand — exact URL, clicks and expected result, against a real backend

     ## Risks

     ## Open questions — links to Q-XX in open-questions.md

     ## Definition of done

     ## Completion notes — filled in when finished: what actually shipped, surprises
     ```

   - Write all task files in Phase 1 so I can see the whole plan, but keep later tasks shorter where
     details depend on earlier ones — mark those sections "to refine before start". **Before a task
     starts, refine its file and get my approval**; the file is the plan for that task.

6. **Agents:** the backend agents in `.claude/agents/` stay as they are. Propose (don't create yet)
   at most 2–3 frontend reviewer agents in `.claude/agents/` (e.g. `web-reviewer` for correctness,
   security, accessibility and backend-contract fit). Explain what each catches that a normal
   review would miss. Create them only after I approve.
7. **Stop and report** in plain words: what exists, what you recommend changing, the design in
   one page, the full task list (from `docs/web/tasks/README.md`), the first 5 tasks in detail, and
   the open questions I must answer. Wait for my approval.

---

## 5. PHASE 2 — BUILDING, ONE TASK AT A TIME

For each task, only after I approve its refined task file in `docs/web/tasks/`:

1. Re-read the task file, its dependencies, and the backend endpoints it uses (controller +
   OpenAPI). Confirm every task it depends on is DONE.
2. Implement the smallest correct change.
3. Run `pnpm check` (lint, typecheck, tests, OpenAPI drift). For screens, also run it against a
   real backend on the throwaway database and check it in the browser yourself.
4. Review your own diff for: backend-contract fit, idempotency/ETag handling, permission and
   organization scoping, error codes, all async states, accessibility, and code you can delete.
5. Report: what changed (files), how I check it by hand (URL, clicks, expected result), anything
   surprising. Fill in the task file's "Completion notes", set its status in
   `docs/web/tasks/README.md`, and add anything notable to `PROGRESS.md`. Stop all servers you
   started. Propose the commit. Wait.

A task is DONE only when its definition of done is met **and I have verified it by hand**. Green tests are
necessary, not sufficient.

The **first reference screen** (after foundations) should be one master-data list + create/edit
(e.g. Products) that proves the whole pattern end to end: cursor list, filters, create with
Idempotency-Key, edit with If-Match and 412 handling, archive/activate, field errors from the
backend, permission-based hiding. Every later screen copies this pattern.

---

## 6. WHEN THE BACKEND IS MISSING SOMETHING

Do not fake it and do not work around it in fragile frontend code. Write it in
`open-questions.md` as:

- what the screen needs
- what the backend provides today (endpoint, fields)
- what is missing
- the smallest backend change that would fix it
- impact if we wait

Then tell me. Mark the task BLOCKED in `docs/web/tasks/README.md` (and in its file) and continue
with independent work.

---

## 7. ASK ME — BUT ONLY WHAT YOU CANNOT FIND

Ask when a decision changes business behaviour, security, permissions, what data a user sees, a
workflow, or the backend contract. Do not ask what the repository answers. One question at a time
when possible, with options and your recommendation. Never re-ask something already decided —
check the decision log in `PROGRESS.md` and `open-questions.md` first.

Questions I expect you may need to raise (answer from the code if you can):

- Which roles use which screens daily (owner/admin, accountant, sales counter, warehouse)?
- Which screens must work on phone/tablet?
- First-run: should the admin see a "complete your company details" screen for the seeded MAIN
  organization?
- Bangla language and dark mode are in `docs/web/BACKLOG.md` — confirm they stay deferred.

---

## 8. QUALITY BAR

To the user: simple, fast, predictable; complexity hidden behind clear screens.
To an engineer: easy to find things, strongly typed from the backend, tested where it matters,
no code without a reason.
To the backend: correct commands, correct keys and versions, no wasted requests, no fake states.

Start with Phase 1. Documents only. Then stop and report.

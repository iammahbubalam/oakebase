# Shared channel — backend ⇄ frontend

Oakebase is built by two kinds of working sessions (human or AI): **backend** (`core/`, `docs/core/`)
and **frontend** (`web/`, `docs/web/`). Each session edits only its own tree. This folder is the
**one place both sides read and write**: gaps, contract changes, questions, bugs found across the
line. It is tracked in git, so it survives sessions, agents and context resets.

If you are an agent starting a session on either side: **read `BOARD.md` before anything else in
your own protocol**, and act on every thread addressed to you.

## Files

| File | What |
|---|---|
| `BOARD.md` | The index. One row per thread, open ones on top. The first thing to read. |
| `threads/<ID>-<slug>.md` | One thread per topic: the ask, the evidence, and an append-only log. |
| `TEMPLATE.md` | Copy this to open a thread. |
| `ACCESS-AND-BUSINESS-GUIDE.md` | The long reference: the business, its flows and ledger rules, and the complete access-control model with the persona acceptance script. Read it once before building any screen that shows or hides an action; owned by the backend. |
| `WEB-ADOPTION-CHECKLIST.md` | The ordered migration of the web from the plan-23 model to locations, org units and scoped permissions (old → new map, affected areas, slices, definition of done). Owned by the backend; the frontend plans against it. |

## IDs — never collide

- `F-NNN` — opened by the **frontend**. `B-NNN` — opened by the **backend**. `O-NNN` — opened by the
  **owner**. Each side numbers only its own prefix, so two sessions opening threads at the same time
  never pick the same id. Next number = highest existing for your prefix + 1.

## Types

| Type | Use it when | Example |
|---|---|---|
| `GAP` | The other side lacks something you need. | "`/me` has no timezone" |
| `BUG` | The other side does something wrong (with proof). | "endpoint returns 500 on empty list" |
| `CONTRACT` | **You** changed something the other side consumes. | new endpoint, renamed field, new error code, new permission |
| `QUESTION` | You need a fact only the other side knows. | "is `occurredAt` allowed in the future?" |
| `OWNER` | A decision only the owner can take (money, law, irreversible, scope). | "should archived customers appear in statements?" |
| `FYI` | Nothing to do; worth knowing. | "frontend now shows X; backend message wording matters" |

## Statuses

`OPEN` → `ACKNOWLEDGED` (receiver has seen it, may give an ETA or a plan) → `ANSWERED` (receiver
says it is done / gives the answer) → `RESOLVED` (**the opener** verified it and closed it).
Also `WONTFIX` (receiver declines, with the reason) and `BLOCKED-ON-OWNER`.

Only the **opener** sets `RESOLVED` — the side that asked is the side that can verify. An `OWNER`
thread is resolved by the owner's answer, written into the log by whichever session received it.

## Rules

1. **One thread, one topic.** Two problems = two threads.
2. **Evidence, not opinion.** Endpoint + request + response, file:line, failing test, the generated
   type. A reader with no context must be able to reproduce it.
3. **Say the smallest change** you would accept, and **what you do until then** (a workaround that
   is honest — never fake data).
4. **The log is append-only.** Add a dated entry; never edit or delete another side's entry. Fix
   your own typo only in an entry not yet read.
5. **Update `BOARD.md` in the same edit** as the thread (status, date). The board must never lie.
6. **Never edit the other side's code** to "help". Ask here. The owner reviews each side separately.
7. **Contract changes are announced, always.** Backend changing OpenAPI, an error code, a permission
   or a behaviour the UI relies on opens a `CONTRACT` thread; the frontend answers after
   `pnpm gen:api` + `pnpm check` with what it changed.
8. **Record decisions where they belong.** The thread links to it: backend → `docs/core/PROGRESS.md`
   decision log or a plan; frontend → `docs/web/decisions.md` (ADR) or a task file.
9. **Commits are the owner's.** Thread files are committed with the side's normal commit (frontend
   commits carry frontend threads, backend commits carry backend ones); never commit unasked.
10. **No secrets here** — no passwords, tokens, keys, real customer data.

## Log entry format

```
- 2026-10-05 · frontend · OPEN — <what happened / what was asked>
- 2026-10-06 · backend · ANSWERED — <what changed, where (file, plan, commit)>
- 2026-10-06 · frontend · RESOLVED — <how it was verified>
```

## Session checklist (both sides)

- **Start:** read `BOARD.md`; handle every `OPEN`/`ACKNOWLEDGED` thread whose *To* is you (answer,
  acknowledge with a plan, or ask back). Check `ANSWERED` threads you opened → verify → `RESOLVED`.
- **During:** found a gap/bug on the other side → open a thread, mark your task BLOCKED if it is,
  continue with independent work.
- **End:** changed anything the other side consumes → `CONTRACT` thread. Board up to date.

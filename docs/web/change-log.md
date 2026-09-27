# Change log — meaningful structural changes only

Newest first. Not a commit log: only changes to structure, process or the contract with the backend.

| Date | Change | Where |
|---|---|---|
| 2026-09-27 | **Phase 1 audit and design** (documents only): architecture documents, API inventory, scaffold audit, open questions, task breakdown. `rules.md` v0 → v1. Process moved from `plans/` to `tasks/` per `MASTER_PROMPT.md`. | `docs/web/**` |
| 2026-09-27 | Generated API types regenerated from the current backend (core plans 18a–18c: cursor envelope on master-data lists). Generated files only — no hand-written code changed. | `web/src/lib/api/openapi.json`, `schema.d.ts` |
| 2026-09-27 | `MASTER_PROMPT.md` and `architecture/rules.md` v0 added by the owner. | `docs/web/` |
| 2026-09-26 | Scaffold committed before design review: Next.js 16.3.6, BFF auth, shadcn, typed client, shell, placeholders. | `web/` (`1a161c5`) |

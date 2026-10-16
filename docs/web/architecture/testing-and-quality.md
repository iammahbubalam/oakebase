# Testing and quality

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`).

## Test by risk, not by coverage (rule L1)

| Risk                                                                                                | Level                                     | Why that level                                                                            |
| --------------------------------------------------------------------------------------------------- | ----------------------------------------- | ----------------------------------------------------------------------------------------- |
| Session refresh, single-flight, cookie handling                                                     | unit (exists: `spring.test.ts`) + one E2E | a bug revokes every session of a user; the unit test drives concurrency deterministically |
| `can(permission, scope)` and scope hierarchy                                                        | unit                                      | pure function; every row of the backend's hierarchy is a case                             |
| Error → category → message mapping                                                                  | unit                                      | pure function; one case per category                                                      |
| Query-key factories include the organization                                                        | unit                                      | a wrong key is a data leak                                                                |
| Mappers (backend view → view shape)                                                                 | unit                                      | cheap, and they are where fields get lost                                                 |
| URL param schemas, `safeNext`                                                                       | unit (`safeNext` exists)                  | untrusted input                                                                           |
| Form behaviour: backend field errors land on fields; submit disabled while pending; 412 keeps input | component test (Testing Library)          | needs React, not a backend                                                                |
| Idempotency-Key reused on retry of the same intent, new on a new intent                             | component test of the mutation hook       | the thing that prevents duplicate documents                                               |
| The reference feature end to end (list → create → edit → 412 → archive)                             | E2E against the real backend              | proves the whole path, incl. the proxy and cookies                                        |
| Critical business flows: purchase → receive → bill → pay; order → deliver → invoice → receive       | E2E against the real backend              | the flows the business runs on (W-085)                                                    |
| Visual layout                                                                                       | owner's manual check per task             | cheaper than screenshot tests for a solo team                                             |

## End-to-end tests (rule L3)

- **Always against the real backend** on a throwaway database (`POSTGRES_DB=oakebase_web` or a
  per-run database), never against mocks of the backend.
- Playwright (`@playwright/test` is already a dev dependency); tests in `web/e2e/`.
- Each test creates its own data through the API with unique codes, so tests do not depend on each
  other or on seed data.
- Local only at first; running them in CI needs Java + Docker in the runner (`BACKLOG.md`).

## Test doubles

Only in test code (rule L4): `test/server-only-stub.ts` exists for Vitest. Stub `fetch` in unit tests
of the API layer; never ship a mock implementation in `src/`.

## Quality gates

| Gate                          | Command                     | Today                                                    | Target                             |
| ----------------------------- | --------------------------- | -------------------------------------------------------- | ---------------------------------- |
| Lint (incl. boundaries, a11y) | `pnpm lint`                 | passes (2 warnings)                                      | passes with boundary rules (W-003) |
| Types                         | `pnpm typecheck`            | passes                                                   | passes                             |
| Format                        | `pnpm format:check`         | **fails (no config)**                                    | passes (W-001)                     |
| Unit + component tests        | `pnpm test`                 | 13 pass                                                  | grows with every task              |
| OpenAPI drift                 | `pnpm gen:api:check`        | passes                                                   | passes                             |
| Build                         | `pnpm build`                | passes                                                   | passes                             |
| Client JS budget              | script (W-077)              | —                                                        | per `performance.md`               |
| Dependency audit              | `pnpm audit --prod` (W-083) | —                                                        | no known high/critical             |
| E2E (local)                   | `pnpm e2e`                  | smoke + the Products reference feature (10 tests, ~21 s) | + critical flows                   |

`pnpm check` runs lint, typecheck, test and format check; W-001 makes it pass. CI (`web.yml`, ADR-023)
runs `pnpm check`, the drift check, the build, the budget and the audit on every push touching
`web/`.

**OpenAPI drift, precisely:** `gen:api:check` proves the committed types match the **committed**
spec. It cannot know the backend changed. The backend chat changes the API → someone runs
`pnpm gen:api` against a running backend → the diff shows exactly what changed → typecheck shows
what broke. That step belongs in the checklist of any task that follows a backend change.

## Definition of done for a task

1. `pnpm check`, `pnpm gen:api:check` and `pnpm build` pass.
2. For a screen: run against the real backend on the throwaway database and checked in the browser.
3. Self-review against `rules.md` / `coding-standards.md` → checklist.
4. Task file, `master-tracker.md`, `PROGRESS.md`, `decisions.md` updated.
5. **The owner has verified it by hand** (rule L6).

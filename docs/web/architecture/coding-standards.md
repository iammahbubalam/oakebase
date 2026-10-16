# Engineering rules — how code is written in `web/`

**Status: ACCEPTED 2026-10-04.** The production rulebook for the frontend: what to do, where it
goes, and what enforces it. Each rule carries its enforcement, as in the backend's `CLAUDE.md`:
`[lint]` ESLint fails · `[type]` TypeScript fails · `[test]` a test fails · `[build]` `next build`
fails · `[review]` only care does. Rule codes in brackets (B1, D5 …) point to `rules.md`, which holds
the reasoning; decisions are in `../decisions.md`. Keep the tags honest — a false `[lint]` buys false
confidence. When a `[review]` rule is broken twice, make a machine enforce it.

The one rule above all: **make the correct path the easiest path.** Every rule below has a ready
building block; use it instead of writing the thing again. The blocks, and how to design new ones, are in
`component-design.md`; the step-by-step recipes are in `../HANDBOOK.md` §6.

---

## 1. Structure

| #   | Rule                                                                                                                                                                                                                                      | Enforced                      |
| --- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------- |
| S1  | Code lives in **area → object**: `features/<area>/<object>/` with the fixed file names `loaders.ts` · `mappers.ts` · `keys.ts` · `queries.ts` · `mutations.ts` · `schemas.ts` · `policies.ts` · `components/` · tests next to their file. | `[review]` + generator        |
| S2  | A new object starts from `pnpm new:object <area>/<object> --view <XxxView> [--route /path]` — never by copying another object.                                                                                                            | `[test]` (`new:object:check`) |
| S3  | Layers import downwards only: `app → features → components (patterns → shell → ui) → data → lib → domain → generated`. (B1)                                                                                                               | `[lint]`                      |
| S4  | Areas import each other only through `index.ts` (browser-safe) or `server.ts` (server-only), and only in the backend's module direction (`features.config.mjs`). (B2)                                                                     | `[lint]`                      |
| S5  | `index.ts` never exports server code; `server.ts` starts with `import "server-only"`. (B8, C5)                                                                                                                                            | `[lint]`                      |
| S6  | Each area registers its menu in `manifest.ts`; the registry lists every area. (B9)                                                                                                                                                        | `[test]`                      |
| S7  | Routes are thin: params → `loadWorkspace` → the area's loader through `attempt()` → the area's component. No logic, no shaping. (B4)                                                                                                      | `[review]`                    |
| S8  | One folder, one kind of thing; a folder exists when its first file does. No `utils/`, `helpers/`, `common/`. (B5, B6)                                                                                                                     | `[review]`                    |
| S9  | `src/generated/` is written by scripts only (`gen:api`, `gen:permissions`).                                                                                                                                                               | `[test]` (drift checks)       |

## 2. Server and client

| #   | Rule                                                                                                                                                                  | Enforced   |
| --- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------- |
| C1  | Server Components by default. A client file is `*.client.tsx` and starts with `"use client"; // <why>`; `error.tsx` always has it. Hooks need no directive. (C2, C10) | `[lint]`   |
| C2  | Pages and layouts are never client components. (C3)                                                                                                                   | `[lint]`   |
| C3  | Server code calls Spring through `serverApi` only; the browser only through `/api/backend` with the browser `api`. No `fetch()` anywhere else. (C9, D1)               | `[lint]`   |
| C4  | Props crossing to the client are the minimum: mapped rows and option lists, never a whole backend view. (C7)                                                          | `[review]` |
| C5  | No Server Actions (`"use server"`). Writes go through the proxy. (E7)                                                                                                 | `[lint]`   |
| C6  | `process.env` only in `lib/config`; `next/headers` and cookies only in session code. (F13, F14)                                                                       | `[lint]`   |

## 3. Reading data

| #   | Rule                                                                                                                                                                                                        | Enforced   |
| --- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------- |
| D1  | Every signed-in page starts with `attempt(() => loadWorkspace(org))`; layout and page share it (once per request).                                                                                          | `[review]` |
| D2  | Loaders run through `attempt()`: 404 → not-found page, 401 → login, any other API failure → `<ErrorState>` on the page. Only bugs reach `error.tsx`. (ADR-031)                                              | `[review]` |
| D3  | Independent loads run in parallel (`Promise.all`). Never one request per row: names come from reference lists loaded once. (D7, D11)                                                                        | `[review]` |
| D4  | Lists use the backend cursor: page 1 prefetched on the server (`prefetched` + `prefetchCursorList`), more with `useCursorList` + `<LoadMoreFooter>`. No page numbers, no totals, never parse a cursor. (D9) | `[review]` |
| D5  | Cache keys come only from `orgKey(...)` / `globalKey(...)` via the object's `keys.ts`. (D5)                                                                                                                 | `[type]`   |
| D6  | Filters live in the URL, parsed with `parseSearchParams`; changed with `useUpdateSearchParams` (replace, not push). (D4)                                                                                    | `[review]` |
| D7  | Map backend views to screen rows in `mappers.ts` (one named function per shape); components never read backend fields. (A3)                                                                                 | `[review]` |
| D8  | No server-side caching of Oakebase data (`'use cache'`, `unstable_cache`, `revalidate`). (D12)                                                                                                              | `[review]` |

## 4. Writing data and forms

| #   | Rule                                                                                                                                                                                                                                                    | Enforced                          |
| --- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------- |
| W1  | Every write is a `useApiMutation` in the object's `mutations.ts`, with `invalidates` declared and `refresh: true` when server-rendered parts show the change. Never retried automatically. (E5, E6)                                                     | `[type]` (`invalidates` required) |
| W2  | Document writes send `Idempotency-Key` (the intent key the helper passes); master-data creates send it too. One key per open form/dialog. (E1)                                                                                                          | `[type]` (generated headers)      |
| W3  | Master-data `PUT`s send `If-Match: ifMatch(version)` and **every editable field** (type the body as `EveryField<Request>`); fields not on the form are carried over. (E2)                                                                               | `[type]`                          |
| W4  | Every form = schema from `data/forms/fields.ts` + `useSubmitForm` + `<FormField>` + `<FormError>` + `<StaleBanner>` + `<FormActions>`. Business codes that belong to a field go in the object's `*_ERROR_FIELDS` with the error catalog's wording. (H5) | `[review]`                        |
| W5  | Codes: `<CodeInput>` on create, `<FixedCode>` on edit — a saved code never changes.                                                                                                                                                                     | `[review]`                        |
| W6  | Small master data (a handful of fields) = list + `<FormDialog>`; big records (products, customers, documents) = list → detail → edit pages.                                                                                                             | `[review]`                        |
| W7  | Archive/activate through `<LifecycleButton>` (confirmation naming the record, 409 ALREADY_* handled). Master data is never deleted. (A6, A7)                                                                                                            | `[review]`                        |
| W8  | Irreversible business commands go through `<ConfirmDialog>` with a verb button; no optimistic updates on business data. (E4)                                                                                                                            | `[review]`                        |

## 5. Errors and states

| #   | Rule                                                                                                                                                                              | Enforced               |
| --- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------- |
| E1  | One error type, `ApiError`, with a `category`; branch on `category` or `code`, never on `message`. (G1)                                                                           | `[review]`             |
| E2  | What the user reads comes from `describe()`; unexpected errors show the `correlationId` to quote. (G2, M1)                                                                        | `[test]` (table tests) |
| E3  | Every async view has loading, empty, error (with retry), success and no-permission states. Empty text never claims "there are none" when the user may just not see them. (G3, F5) | `[review]`             |
| E4  | Failure keeps the user's work: form values, filters and loaded rows survive an error. (G4, G5)                                                                                    | `[test]`               |
| E5  | "Not found" and "not yours" read the same: "Not found, or not available to you." (F5)                                                                                             | `[review]`             |

## 6. Security and permissions

| #   | Rule                                                                                                                                                                                           | Enforced          |
| --- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------- |
| P1  | The UI hides, the backend decides: buttons from `can(session, Permission.X, scope)` with the record's real scope; menus from `canAnywhere`. Permission codes are generated constants. (F3, F4) | `[type]`          |
| P2  | The organization comes from the resolved route, never from a form field or the client.                                                                                                         | `[review]`        |
| P3  | Tokens only in httpOnly cookies; nothing sensitive in browser storage or `NEXT_PUBLIC_*`. (F1, F8, F12)                                                                                        | `[review]`        |
| P4  | Calls to Spring on a user's behalf forward their address (`clientHeaders`). (ADR-033)                                                                                                          | `[test]`          |
| P5  | No `dangerouslySetInnerHTML`; redirects through `safeNext`. (F6, F7)                                                                                                                           | `[lint]` `[test]` |
| P6  | No secret in any committed file; test passwords come from the environment or git-ignored files.                                                                                                | `[review]`        |

## 7. UI components

| #   | Rule                                                                                                                                                                       | Enforced                   |
| --- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------- |
| U1  | `components/ui` = shadcn/native primitives that know nothing of Oakebase; one primitive per job. (H1)                                                                      | `[lint]` (layers)          |
| U2  | A pattern goes to `components/patterns` on its **second real use**, not before; no universal table, form or workflow component. (B7, H3)                                   | `[review]`                 |
| U3  | Statuses and enums are shown through a meta map written `satisfies Record<TheEnum, StatusMeta>` and `<StatusBadge>` — a new backend value fails the build. (J2)            | `[type]`                   |
| U4  | Money, quantities and dates only through `formatMoney` / `formatQuantity` / `formatDateTime` (or `<MoneyText>`, `<DateTimeText>`); never a JS `number` for money. (H7, H8) | `[review]`                 |
| U5  | Semantic tokens only (`bg-status-success`, `text-muted-foreground`), never raw colours.                                                                                    | `[review]`                 |
| U6  | Accessibility: every input labelled (`FormField`), errors linked and announced, focus moved to the first error and to dialog headings, everything keyboard-reachable. (H2) | `[test]` (component + e2e) |

## 8. TypeScript and code

| #   | Rule                                                                                                                                                                                                        | Enforced                             |
| --- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------ |
| T1  | `strict` + `noUncheckedIndexedAccess`. No `any`; no `!` without a comment proving it; no `@ts-ignore`. (J1)                                                                                                 | `[type]` `[review]`                  |
| T2  | Backend shapes come from `generated/schema.d.ts`; never re-declared by hand. (A2)                                                                                                                           | `[review]`                           |
| T3  | Names in Oakebase's words: `load<Thing>`, `use<Verb><Thing>`, `can<Verb><Thing>`, `to<Shape>`, `<things>Keys`, components `ProductForm`, not `Form2`. Files `kebab-case`, client files `*.client.tsx`. (J4) | `[review]`                           |
| T4  | Comments say **why**: required on `"use client"`, on a disabled lint rule (`-- reason`), on a dependency on a non-obvious backend behaviour (cite the code), on a non-null assertion. (J3)                  | `[lint]` (disable reason) `[review]` |
| T5  | Small files with one responsibility; a file that needs scrolling to understand is split by responsibility. Index keys only on static placeholders (skeletons).                                              | `[review]`                           |
| T6  | No dead code, no speculative abstraction, no commented-out code.                                                                                                                                            | `[review]`                           |

## 9. Performance

| #   | Rule                                                                                                                                       | Enforced                   |
| --- | ------------------------------------------------------------------------------------------------------------------------------------------ | -------------------------- |
| R1  | JS budgets per page (ADR-034): page-specific code ≤ 40 KiB login · 60 simple · 80 list · 120 form (gzip). A task that exceeds one says so. | `[review]` (script: W-077) |
| R2  | Server-render by default; heavy client libraries stay out of entry pages (no schema library on the login page).                            | `[review]`                 |
| R3  | `"sideEffects": ["*.css"]` stays, so area barrels tree-shake.                                                                              | `[review]`                 |

## 10. Tests

| #   | Rule                                                                                                                                              | Enforced   |
| --- | ------------------------------------------------------------------------------------------------------------------------------------------------- | ---------- |
| Q1  | Logic that decides something (mappers, schemas, policies, error mapping) is a plain function with a unit test. (L2)                               | `[review]` |
| Q2  | Component tests check behaviour the user sees (roles, labels, text), not implementation.                                                          | `[review]` |
| Q3  | End-to-end tests run against the real backend on a throwaway database; each run creates its **own** organization and data with unique codes. (L3) | `[review]` |
| Q4  | Tests are deterministic: no real timers or sleeps (`testQueryClient`, fake timers, Playwright auto-waiting).                                      | `[review]` |
| Q5  | Every lint rule has a fixture that fires; a rule without one fails `lint:fixtures`.                                                               | `[test]`   |

## 11. Definition of done (every task)

1. `pnpm check` — lint, 35 lint fixtures, generator self-test, types, unit tests, format, API /
   permission / inventory drift.
2. `pnpm build`.
3. `OAKEBASE_E2E_PASSWORD=… pnpm e2e` — all suites green; a new screen adds its journey.
4. Checked by eye in the browser (desktop and phone width).
5. Self-review against this file; anything over budget or not built is written down.
6. Task file, tracker, `PROGRESS.md`, change log (and an ADR if a decision was taken) updated.
7. **The owner has verified it by hand.** Commits only when the owner says so; no AI attribution.

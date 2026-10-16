# Audit of the existing `web/` scaffold (commit `1a161c5`)

**Date:** 2026-09-27 · **Status:** Phase 1 finding, for the owner's review.

The scaffold was built before its design was reviewed. This file decides, piece by piece, what to
**keep**, **change** or **remove**, with the evidence. Nothing here has been changed yet — each
"change" and "remove" is a task in `docs/web/tasks/`.

## What I measured (not guessed)

| Check                   | Result                                                                                                                         | How                                                |
| ----------------------- | ------------------------------------------------------------------------------------------------------------------------------ | -------------------------------------------------- |
| `pnpm lint`             | pass, 2 warnings (`_url`, `_init` unused in `src/lib/server/spring.test.ts:37`)                                                | ran it                                             |
| `pnpm typecheck`        | pass                                                                                                                           | ran it (`next typegen && tsc --noEmit`)            |
| `pnpm test`             | 13 tests pass (3 files)                                                                                                        | ran it                                             |
| `pnpm gen:api:check`    | pass, after regenerating the spec from the current backend (plans 18a–c envelopes; +791/−375 lines in the two generated files) | ran it                                             |
| `pnpm format:check`     | **fails** — 40 files; there is no Prettier config, so `pnpm check` can never pass                                              | ran it                                             |
| `pnpm build`            | builds; `/` and `/login` are **prerendered static**; `/[...section]` and the API routes are dynamic                            | `next build` route table                           |
| Client JavaScript, gzip | `/` **218 KiB** (12 chunks) · `/login` **312 KiB** (11 chunks)                                                                 | summed the chunks each prerendered HTML references |
| Biggest single chunk    | **110 KiB gzip is zod 4** (on the login page)                                                                                  | chunk content search                               |

`/` being static is the symptom of the main architectural issue below: the home page is a Client
Component that fetches its data in the browser after it loads.

## The main finding — the scaffold is a client-side SPA inside Next.js

All session, organization and permission data is fetched **in the browser, after the page loads**:

- `src/lib/session/workspace.tsx:1` is `"use client"`; `:35-39` fetch `/me` and `/organizations`
  with TanStack Query after mount; `:42-44` read the selected organization from `localStorage`.
- `src/app/(app)/page.tsx:1` makes the **whole home page** a Client Component only to call
  `useWorkspace()` (breaks rules C3/C8).
- `src/components/app-shell/sidebar.tsx:1` and `topbar.tsx:1` are client for the same reason.

Consequences for Oakebase specifically:

1. **The server never knows the organization.** It lives in `localStorage` (`workspace.tsx:24`), so
   no Server Component can load organization-scoped data — every page would have to be a client
   page. That is the SPA we were told not to build (MASTER_PROMPT §4).
2. **Cache isolation is not guaranteed.** Query keys are `["me"]`, `["organizations"]`
   (`workspace.tsx:35-38`) and nothing forces a feature's keys to include `organizationId`. On
   organization switch the top bar calls `invalidateQueries()` (`topbar.tsx:31`), which **refetches
   but keeps showing the old organization's data until the refetch lands**.
3. **Two tabs, two organizations, one `localStorage`.** Switching in one tab silently changes what
   the other tab's next request uses.
4. **`can()` is scope-blind** (`workspace.tsx:63`): it uses the flat `permissions` list, which the
   backend itself warns against — `MeController` javadoc: "a UI built on the flat answer shows
   buttons that fail when pressed". A storekeeper who may sell only in warehouse W would see "Sell"
   everywhere.
5. **Session refresh happens only in the `/api/backend` route handler.** A Server Component cannot
   set cookies during render (Next docs, `cookies.md`: "Setting cookies is not supported during
   Server Component rendering"), so once pages load data on the server, an expired access token has
   nowhere to be refreshed. See `auth-and-permissions.md` → ADR-009.

The fix is a design decision, not a patch: `server-client-boundary.md` and `data-flow.md`
propose it, and ADR-008/ADR-009/ADR-012 in `open-questions.md` ask the owner to choose.

## Piece by piece

### Configuration and tooling

| Piece                                                 | Verdict                        | Evidence and reason                                                                                                                                                                                                                         |
| ----------------------------------------------------- | ------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `package.json` scripts                                | **Keep**, change `check`       | Scripts are right; `check` fails on formatting only because there is no Prettier config (W-001).                                                                                                                                            |
| `shadcn` in `dependencies`                            | **Change** → `devDependencies` | `package.json:34`. It is the CLI plus the `shadcn/tailwind.css` import used at build time (`globals.css:3`); nothing imports it at runtime.                                                                                                 |
| `next-themes`                                         | **Remove**                     | `package.json:28`; only used by `components/ui/sonner.tsx:3,8`, with no `ThemeProvider` anywhere, so it always reads "system". Dark mode is deferred (`BACKLOG.md`).                                                                        |
| `zod` in client bundles                               | **Change** (decision)          | 110 KiB gzip on `/login` for a two-field form. Options in ADR-019: `zod/mini` on the client, or client forms without a schema library.                                                                                                      |
| `@playwright/test`                                    | **Keep**, wire later           | In `devDependencies` but there is no config and no test (W-026).                                                                                                                                                                            |
| `reactCompiler: true` + `babel-plugin-react-compiler` | **Keep**, record               | `next.config.ts:5`. Stable in Next 16 (`reactCompiler.md`), removes most hand-written memoization. Needs an ADR because it was chosen without review (ADR-006 proposed).                                                                    |
| `next.config.ts`                                      | **Change**                     | No `typedRoutes` (stable: links become type-checked), no `poweredByHeader: false`, no security headers. W-005.                                                                                                                              |
| `tsconfig.json`                                       | **Change** (small)             | `strict: true` ✔. Add `noUncheckedIndexedAccess` (catches `rows[0].x` on empty lists — common in ERP tables); drop `allowJs`. W-005.                                                                                                        |
| `eslint.config.mjs`                                   | **Change**                     | Next defaults only (`:5-16`): nothing enforces folder boundaries, cycles or "no `fetch` in components". W-003.                                                                                                                              |
| `vitest.config.mts`                                   | **Keep**                       | `server-only` aliased to a stub (`:11`) is right. `jsdom` for every test is slower than needed for pure logic — minor.                                                                                                                      |
| `.gitignore`, `.env.example`                          | **Keep**                       | `.env*` ignored with `!.env.example` (`.gitignore:34-35`); only `OAKEBASE_API_URL`, server-only.                                                                                                                                            |
| `README.md`                                           | **Change**                     | create-next-app boilerplate (mentions `npm`, Vercel). W-004.                                                                                                                                                                                |
| `AGENTS.md` / `CLAUDE.md`                             | **Keep + extend**              | Keep the Next.js block (re-added by `next dev`); add a pointer to `docs/web/architecture/rules.md`. W-004.                                                                                                                                  |
| `components.json`                                     | **Change**                     | Aliases (`utils: @/lib/utils`, `hooks: @/hooks`) must match the approved folder structure so `shadcn add` writes to the right place. W-002.                                                                                                 |
| `scripts/gen-api.mjs`                                 | **Keep**                       | Works. Note: `--check` compares the types with the **committed** spec only; it cannot notice that the backend moved on. Drift against the live backend is caught when someone runs `pnpm gen:api` (documented in `testing-and-quality.md`). |
| `src/lib/api/openapi.json`, `schema.d.ts`             | **Keep**                       | Generated, committed. Regenerated in Phase 1 from the current backend.                                                                                                                                                                      |

### Authentication and the BFF

| Piece                                            | Verdict           | Evidence and reason                                                                                                                                                                                                                                                                                                                                                                                                               |
| ------------------------------------------------ | ----------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| httpOnly cookies `oke_at` / `oke_rt` / `oke_dev` | **Keep**          | `lib/server/session.ts:10-23`: httpOnly, `SameSite=Lax`, `Secure` in production. Matches the approved BFF decision (ADR-002).                                                                                                                                                                                                                                                                                                     |
| `refreshOnce` single-flight                      | **Keep**          | `lib/server/spring.ts:23-34`, tested (`spring.test.ts`). The backend revokes the whole session on a reused refresh token, so this matters. **Move** its call site: see ADR-009.                                                                                                                                                                                                                                                   |
| No timeout on calls to Spring                    | **Change**        | `spring.ts:37`, `:54`, proxy `route.ts:69` — a hung backend hangs the request forever. Add `AbortSignal.timeout`. W-007.                                                                                                                                                                                                                                                                                                          |
| `proxy.ts` route guard                           | **Keep + change** | `:9-23` is an optimistic cookie check (what the Next docs recommend). Its matcher excludes `/api` (`:26`), and it does not refresh. ADR-009 proposes making it the **one** place a refresh happens.                                                                                                                                                                                                                               |
| `/api/auth/login`, `/api/auth/logout`            | **Keep**          | Same-origin check, zod-validated body, backend error passed through, device cookie set.                                                                                                                                                                                                                                                                                                                                           |
| `/api/backend/[...path]` proxy                   | **Keep + change** | Right idea (the browser never sees a token). Changes: (1) **stop inventing an `Idempotency-Key`** for every POST (`route.ts:42-44`) — it hides a missing per-intent key, so a client retry becomes a **second document** instead of a replay (rule E1); (2) allow only `api/v1/…` and refuse `api/v1/auth/*` (`:32` accepts any `api/…`); (3) forward `X-Correlation-Id` both ways (`:24-25` drop it); (4) timeout. W-008, W-013. |
| `lib/server/origin.ts`                           | **Keep**          | Origin vs Host check on writes; trusts `X-Forwarded-Host` (`:12`) — fine behind a proxy we control; noted in `security.md`.                                                                                                                                                                                                                                                                                                       |

### Data layer

| Piece                            | Verdict           | Evidence and reason                                                                                                                                                                                                                                                                                                                                                                          |
| -------------------------------- | ----------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `lib/api/client.ts` typed client | **Keep + split**  | One `openapi-fetch` client for the browser is right. On the server it points at `http://localhost/api/backend` (`:15`) — a Server Component would call **itself** on port 80. The server needs its own `server-only` client that calls Spring directly with the cookie's token (Next docs, `backend-for-frontend.md` → Caveats: "do not call Route Handlers from Server Components"). W-007. |
| `unwrap()` redirecting on 401    | **Change**        | `client.ts:25-30` does a navigation side effect inside the data layer. Move session-expiry handling to one place (`auth-and-permissions.md`).                                                                                                                                                                                                                                                |
| `lib/api/errors.ts` `ApiError`   | **Keep + extend** | Right shape (`code`, `correlationId`, `details`, `fieldErrors()`), tested. Missing: an error **category** (network, 401, 403, 404, 409, 412, 422, 428, 429 + `Retry-After`, 503, 5xx) — 412/422/428/503 are real backend statuses (`GlobalExceptionHandler.statusFor`). W-006.                                                                                                               |
| `lib/api/use-cursor-list.ts`     | **Keep + move**   | Correct `{items,nextCursor}` handling. Nothing forces the key to include `organizationId`. W-014.                                                                                                                                                                                                                                                                                            |
| `app/providers.tsx` QueryClient  | **Keep + change** | Per-render client via `useState` is right. Keys, org scoping and cache reset move to `data/query` (W-012). Provider wraps the whole `<body>` including `/login`, which needs none of it (`layout.tsx:28`).                                                                                                                                                                                   |

### Session, navigation and shell

| Piece                                                                 | Verdict                  | Evidence and reason                                                                                                                                                                                                                                                                                            |
| --------------------------------------------------------------------- | ------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `lib/session/workspace.tsx`                                           | **Replace**              | See the main finding. Session, organization and permissions are resolved on the server (W-009, W-010, W-011).                                                                                                                                                                                                  |
| `lib/nav.ts`                                                          | **Keep idea, change**    | One list of modules is good. But permission codes are free strings (`:34`, `:69`… a typo silently hides a menu) and it imports icons from `lucide-react` inside `lib` (`:1-13`). Use generated permission constants (W-010) and move it to `components/layout`.                                                |
| `lib/safe-next.ts`                                                    | **Keep**                 | Open-redirect guard, tested. Moves to `lib/url`.                                                                                                                                                                                                                                                               |
| `lib/utils.ts` (`cn`)                                                 | **Keep**                 | shadcn convention.                                                                                                                                                                                                                                                                                             |
| `app/layout.tsx` fonts                                                | **Change**               | `globals.css:10` sets `--font-sans: var(--font-sans)` — a self-reference, so the app never uses the Geist font the layout loads (`layout.tsx:6-9` defines `--font-geist-sans`). Also `next/font/google` downloads at build time: an offline build fails. W-016.                                                |
| `app/(app)/layout.tsx`                                                | **Change**               | Server layout ✔, but everything it renders depends on client-side fetching.                                                                                                                                                                                                                                    |
| `app/(app)/page.tsx`                                                  | **Change**               | Client page (`:1`). Becomes a Server Component.                                                                                                                                                                                                                                                                |
| `app/(app)/[...section]/page.tsx`                                     | **Keep for now**         | Server Component, `notFound()` for unknown paths (`:13`). Delete when the last module has a real screen.                                                                                                                                                                                                       |
| `app/(auth)/login/*`                                                  | **Keep + small changes** | Right split: server page, client form leaf. Change: show `correlationId` on unexpected errors; zod size (ADR-019).                                                                                                                                                                                             |
| `components/app-shell/sidebar.tsx`, `topbar.tsx`                      | **Change**               | Server-render the menu; keep only the active-link highlight, the organization switcher and sign-out as client leaves. Sign-out must be a **full reload** (Next docs, `preserving-ui-state.md`: "using `window.location.href` … clears all client-side state"); today it is `router.replace` (`topbar.tsx:17`). |
| `components/states/states.tsx`                                        | **Keep content, split**  | `EmptyState`, `ErrorState` (shows code + correlationId ✔) and `PageHeader` — a header is not a "state". Moves to `components/patterns`.                                                                                                                                                                        |
| `components/ui/*` (12 shadcn primitives)                              | **Keep**                 | Owned code on Base UI. Missing primitives (select, textarea, tabs, checkbox, combobox, date input, sheet) are added per task, not in advance (rule B5).                                                                                                                                                        |
| `components/ui/sonner.tsx`                                            | **Change**               | Drop `next-themes` (`:3,8`).                                                                                                                                                                                                                                                                                   |
| Empty folder `src/app/(app)/catalog/products/`                        | **Remove**               | Untracked, empty.                                                                                                                                                                                                                                                                                              |
| No `error.tsx` / `not-found.tsx` / `loading.tsx` / `global-error.tsx` | **Add**                  | Rule G6; Next production checklist. W-019.                                                                                                                                                                                                                                                                     |

### Tests

| Piece                                    | Verdict  | Evidence                                         |
| ---------------------------------------- | -------- | ------------------------------------------------ |
| `spring.test.ts` (single-flight refresh) | **Keep** | The riskiest code path; fix the 2 lint warnings. |
| `errors.test.ts`, `safe-next.test.ts`    | **Keep** | Pure-function tests, the right level.            |

### Documents

| Piece                           | Verdict             | Reason                                                                                                |
| ------------------------------- | ------------------- | ----------------------------------------------------------------------------------------------------- |
| `docs/web/plans/01-scaffold.md` | **Keep as history** | Its "approved" status predates this review. Superseded by `MASTER_PROMPT.md` and `tasks/`.            |
| `docs/web/PROGRESS.md`          | **Rewritten**       | Now tracks the Phase 1/Phase 2 process.                                                               |
| `docs/web/BACKLOG.md`           | **Keep**            | Only genuinely deferred items (Bangla, dark mode, printable invoice, Playwright in CI, holds screen). |

## Summary

Keep: the BFF cookie session, the refresh single-flight, the typed client generation, the error
type, the shadcn primitives, the login split. Change: where data is loaded (server first), where the
organization lives (not `localStorage`), how permissions are checked (scope-aware), where refresh
happens (one place), the proxy's invented idempotency keys, the tooling gates. Remove: `next-themes`,
the empty folder. Nothing needs a rewrite from zero — but the data-loading model does need a
decision before any screen is built on it.

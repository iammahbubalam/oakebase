# Web plan 01 — the web project: Next.js scaffold a frontend team can build on

> **Superseded 2026-09-27.** Kept as history. Its "approved" status covered the tool choices
> (ADR-001 … ADR-004), not the scaffold's design. The design is being reviewed under
> `docs/web/MASTER_PROMPT.md`; see `architecture/existing-web-audit.md` and `tasks/`.

Status: **approved 2026-09-26** (owner): BFF auth with httpOnly cookies, shadcn/ui + Tailwind, pnpm.

## Goal

Set up `web/` so frontend developers start on screens on day one, not on plumbing: sign-in works,
every API call is typed from the backend's own OpenAPI spec, lists page the same way, errors show
the backend's error code, and one reference screen shows the pattern every other screen copies.

## Stack (versions checked 2026-09-26)

| Concern              | Choice                                                                             | Why                                                                          |
| -------------------- | ---------------------------------------------------------------------------------- | ---------------------------------------------------------------------------- |
| Framework            | **Next.js 16.3.6** (current latest), App Router, React 19, TypeScript `strict`     | Owner's choice                                                               |
| Package manager      | **pnpm** via corepack (Node 24 on this machine)                                    | fast, strict dependency tree; lockfile committed                             |
| Styling / components | **Tailwind CSS 4 + shadcn/ui** (components copied into the repo, not a dependency) | owned code, accessible primitives, no theme lock-in                          |
| Server state         | **TanStack Query 5**                                                               | caching, retries, cursor pages (`useInfiniteQuery`)                          |
| API client           | **openapi-typescript 7 + openapi-fetch** generated from `/v3/api-docs`             | types come from the backend; a renamed field fails the build, not production |
| Forms                | react-hook-form 7 + zod 4                                                          | validation mirrors the backend's Bean Validation                             |
| Unit tests           | Vitest + Testing Library                                                           |                                                                              |
| End-to-end           | Playwright (one smoke flow against `make demo` data)                               |                                                                              |
| Lint / format        | ESLint (Next config) + Prettier                                                    |                                                                              |

## Auth — backend-for-frontend (owner-approved)

The backend issues an RS256 access token (15 min) and a rotating refresh token bound to an
`X-Device-Id` (30 days, reuse revokes the whole family). Keeping those in the browser (memory +
localStorage) exposes the refresh token to any XSS. Instead:

- The browser only ever talks to the Next.js server. Next.js route handlers (`/api/auth/login`,
  `/refresh`, `/logout`) call the Spring API and keep both tokens in **httpOnly, Secure,
  SameSite=Lax cookies**, plus a stable device id cookie.
- A catch-all proxy route (`/api/backend/[...path]`) forwards every call to Spring with
  `Authorization: Bearer …`, refreshes once on 401 and retries, adds an `Idempotency-Key` to every
  POST (rule 13), and passes `If-Match`/`ETag` through for master-data edits.
- A route guard (`proxy.ts`, Next 16's replacement for `middleware.ts`) sends anyone without a
  session to `/login`.
- Side effects: no CORS needed (server-to-server), and the backend's CSRF-off reasoning stays true —
  Spring still only ever sees a header token. The browser↔Next hop is protected by SameSite cookies
  plus an origin check on mutating proxy calls.

## In scope

- `web/` scaffolded with the stack above; `pnpm dev|build|lint|typecheck|test|e2e|gen:api`.
- `gen:api`: pulls `/v3/api-docs` from a running backend into `src/lib/api/schema.d.ts`
  (committed, so the web build does not need Java running). CI fails if it is out of date.
- `src/lib/api/`: typed client, the BFF proxy, error type carrying `code`/`message`/
  `correlationId`/`details` exactly as the backend's error shape, `Idempotency-Key` handling,
  a `useCursorList` hook over core plan 18's `{items, nextCursor}` envelope.
- App shell: sign-in page, sidebar grouped by module (Sales, Purchasing, Inventory, Accounting,
  Customers, Suppliers, Catalog, Organization, Users), user menu with sign-out, organization/branch
  switcher (scope comes from the signed-in user), empty-state and error-state components, toast
  for errors showing the backend's `code`.
- **One reference screen, end to end:** Products — cursor list, create, edit with `If-Match`,
  archive, field errors mapped from the backend's `details`. Every other screen copies it.
- Placeholder routes for every sidebar item ("coming soon"), so navigation is complete.
- Env: `OAKEBASE_API_URL` (server-only), `.env.example`; nothing secret committed (rule 15).
- CI: `.github/workflows/web.yml` — install, lint, typecheck, unit tests, `gen:api` drift check,
  build. Playwright runs locally against `make demo` (needs Java + Docker; not in CI yet).
- `Makefile`: `make web` (dev server), `make web-check`.
- `web/README.md` (how to run, how the pieces fit) and `web/AGENTS.md` (conventions for humans and
  AI helpers: where a new screen goes, how to call the API, how errors and forms work, what not to
  do — e.g. never call Spring directly from the browser, never store tokens in localStorage).
- Root `.gitignore` extended for `web/node_modules`, `.next`, Playwright output.

## Out of scope

- Any screen beyond Products (the frontend team's work, one per module).
- Internationalisation (Bangla), dark mode, charts, printing invoices (Mushak with VAT later).
- Deploying the web app; a Dockerfile is included, hosting is not.
- Offline / PWA.

## Depends on

Core plan 18 (`docs/core/plans/18-frontend-readiness.md`) for the list envelope and stable `operationId`s the generated client names come from.
This plan can start in parallel (scaffold, auth, shell); the Products screen lands after core plan 18's
pagination change.

## Tests

- Unit: the proxy's refresh-once-then-retry, `Idempotency-Key` added only to POST, error parsing,
  `useCursorList` page stitching.
- E2E smoke (Playwright, against `make demo`): sign in → products list pages → create a product →
  see a backend validation error on a duplicate code → sign out.
- CI green on lint, typecheck, unit, build, spec drift.

## How the human verifies it by hand

```bash
make demo            # backend + demo company (core plan 18), prints logins
make web             # http://localhost:3000
# sign in as the printed admin → Products → scroll (pages load) → add a product → edit it
# → try a duplicate code (red field error with the backend's message) → sign out → back at /login
# DevTools → Application → no tokens in localStorage; cookies are httpOnly
```

## Open questions

- None. Owner answered all three: BFF auth, shadcn/ui + Tailwind, pnpm.

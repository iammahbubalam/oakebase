# System design — the overview

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`). Read this first; the other files go deeper. Decisions
still open are marked with their question number in `docs/web/open-questions.md`.

## What the web app is

The screen side of Oakebase: a single-tenant, multi-branch ERP for one distribution business. The
Spring backend (`core/`) owns every rule, number and permission; the web app shows them and sends
the user's commands. It never invents a business rule, a field or a calculation (rule A1).

## Runtime model

```
 ┌─────────────┐   HTML, RSC payload, JSON     ┌──────────────────────────────┐   JSON + Bearer    ┌──────────────┐
 │   Browser   │ ◄──────────────────────────►  │  Next.js server (web/)       │ ◄────────────────► │ Spring (core)│
 │             │   cookies: oke_at, oke_rt,     │  • proxy.ts: guard + refresh │   /api/v1/…        │  + Postgres  │
 │ no tokens,  │   oke_dev (httpOnly)           │  • pages: server rendering   │                    │              │
 │ no secrets  │                                │  • /api/auth/*: sign in/out  │                    │              │
 └─────────────┘                                │  • /api/backend/*: proxy     │                    └──────────────┘
                                                └──────────────────────────────┘
```

- **Next.js is a backend-for-frontend** (ADR-002). The browser talks only to it. It keeps the
  session in httpOnly cookies and calls Spring with the bearer token.
- **Pages render on the server** and load their data there (server-first). The browser gets
  finished HTML plus small interactive islands.
- **Interactive reads and all writes** go through one door, `/api/backend/…`, which adds the token
  and forwards to Spring unchanged.
- **One Next.js instance** in V1 (single-flight refresh depends on it — ADR-026).

## Layers

| Layer          | Folder                            | Knows about                                                           |
| -------------- | --------------------------------- | --------------------------------------------------------------------- |
| Routes         | `app/`                            | which feature renders which URL                                       |
| Features       | `features/<area>/`                | one Oakebase area: its screens, loaders, queries, mutations, policies |
| Shared UI      | `components/{layout,patterns,ui}` | how things look and behave, not what they mean                        |
| Backend access | `data/{api,query,session}`        | how to talk to Spring and cache the answers                           |
| Infrastructure | `lib/{session,url,errors}`        | cookies, URLs, error wording                                          |
| Vocabulary     | `domain/`                         | Oakebase concepts: money, dates, permissions, scope                   |

Dependencies point one way (`folder-structure.md` → Dependency direction) and the lint enforces it.

## How one screen works (Products, the reference feature)

1. `GET /main/catalog/products` → `proxy.ts` sees a valid session (refreshes if needed).
2. The page resolves the organization from the URL and starts, in parallel, `getSession()` (one
   `/me`) and `loadProductsPage(org)` (Spring `GET /api/v1/products`).
3. The server renders the table rows and hands page 1 to the client's query cache.
4. "Load more" → browser → `/api/backend/api/v1/products?cursor=…` → Spring → rows append.
5. "New product" → form → `POST /api/backend/api/v1/products` → Spring validates → success →
   the list key is invalidated → the list shows the new product.
6. Edit → `PUT … If-Match: "3"` → someone else saved first → 412 → "changed by someone else — reload".

## Document map

| Question                                                         | File                                    |
| ---------------------------------------------------------------- | --------------------------------------- |
| Where does a file go, what may import what?                      | `folder-structure.md`                   |
| Server or client component? The open data-model choice (ADR-008) | `server-client-boundary.md`             |
| How data moves, cache keys, races                                | `data-flow.md`, `state-and-cache.md`    |
| Sessions, refresh, `can()`, the organization in the URL          | `auth-and-permissions.md`               |
| What the user sees when something fails                          | `errors-and-recovery.md`                |
| Threats and headers                                              | `security.md`                           |
| JS budget, streaming, large lists                                | `performance.md`                        |
| Tokens, primitives, patterns                                     | `design-system.md`, `ui-ux-patterns.md` |
| How code is written and reviewed                                 | `coding-standards.md`                   |
| Tests and gates                                                  | `testing-and-quality.md`                |
| Packages and the add-a-package checklist                         | `dependencies.md`                       |
| Every backend endpoint                                           | `api-inventory.md`                      |
| What the scaffold got right and wrong                            | `existing-web-audit.md`                 |
| The rules, short and enforceable                                 | `rules.md`                              |

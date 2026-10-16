# Server and client boundary

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`). The decision procedure below is the rule every
component goes through. The choice at the end is decided: option (a), ADR-008.

Sources: Next.js 16 docs shipped in `web/node_modules/next/dist/docs/01-app/` —
`01-getting-started/05-server-and-client-components.md`, `06-fetching-data.md`,
`02-guides/server-and-client-boundary.md`, `data-security.md`, `backend-for-frontend.md`,
`client-side-data-fetching/tanstack-query.md`.

## Why it matters here

- A Server Component's code **never ships to the browser**; a Client Component's code does, and
  everything it imports comes with it ("Once a file is marked with `"use client"`, all of its imports
  and the components it directly renders are included in the client bundle").
- Props crossing to a Client Component are **serialized into the page** and visible to the user
  (`data-security.md`: "Props are serialized and sent to the browser").
- For Oakebase, most screens are tables and documents: rendering them on the server means less
  JavaScript, no loading spinner on first view, and tokens that never leave the server.

## The decision procedure (apply to every component)

1. **Start as a Server Component.** No directive.
2. **Does this component itself need** state, effects, event handlers, browser APIs (`window`,
   `localStorage`), or a client-only library (react-hook-form, TanStack Query hooks)?
   - No → stay server. Done.
   - Yes → make **only the smallest leaf** that needs it a Client Component (`*.client.tsx`). Never
     the page, never the layout.
3. **Does a client wrapper need to show server-rendered content** (a dialog, tabs, a collapsible)?
   → pass that content as `children` or another prop from the server. The content stays server;
   the wrapper only receives its rendered output.
4. **Does data cross the boundary?** → pass the minimum the client needs: `id`, `version`, the
   fields the form edits. Never a whole backend object "just in case", never anything secret.
5. **Does it touch cookies, tokens, secrets, `process.env`, or the server API client?** → it is a
   `server-only` module. The build fails if client code imports it.
6. **Every `"use client"` file starts with a one-line reason:**
   `"use client"; // form state + field errors (react-hook-form)`.
7. **Native HTML first.** `<details>`, `<form>` posting to a route, `<a>` — interactivity that the
   browser provides does not need a Client Component (`server-and-client-boundary.md` → "State and
   interactivity").

The target shape of a page:

```
Server page  — reads params, resolves session + organization, starts loaders in parallel
 ├── server header, breadcrumbs, table rows, document body
 ├── <Suspense> slower sections stream in (e.g. a statement below the customer header)
 └── small client islands: "load more", filters, row actions, forms, dialogs, the org switcher
```

Watch-outs from the docs:

- **Compound components break across the boundary** (`Menu.Item` from a Server Component is
  `undefined`): export client pieces as named exports.
- **Functions cannot be props from server to client**, except Server Actions.
- **Context providers** are Client Components; render them as deep as possible, wrapping
  `{children}` only.
- **Layouts do not re-render on navigation** — never do an auth _check_ in a layout; do it where the
  data is read (`authentication.md` → "Layouts and auth checks").

## The scaffold, run through the procedure

| Component (today)                          | Today                                                      | Should be                                                                                                                                              | Why                                                    |
| ------------------------------------------ | ---------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------ |
| `app/(app)/page.tsx`                       | client                                                     | **server**                                                                                                                                             | Only reads session data — the server has it.           |
| `app/(app)/layout.tsx`                     | server wrapping a client provider that fetches after mount | **server**, resolves session + organization                                                                                                            | Server owns session and structure (rule C8).           |
| `lib/session/workspace.tsx`                | client provider, fetches `/me` + `/organizations`          | **removed**; server `getSession()` (`data/session`), plus a tiny client context only for values client leaves need (organization id, a `can` snapshot) | See `existing-web-audit.md` → main finding.            |
| `components/app-shell/sidebar.tsx`         | client (whole menu)                                        | **server** menu + client `active-link` leaf                                                                                                            | Only the "current page" highlight needs `usePathname`. |
| `components/app-shell/topbar.tsx`          | client (whole bar)                                         | **server** bar + client leaves: `organization-switcher.client.tsx`, `sign-out-button.client.tsx`                                                       | Names and layout are static per request.               |
| `app/(auth)/login/page.tsx`                | server                                                     | server ✔                                                                                                                                               |                                                        |
| `app/(auth)/login/login-form.tsx`          | client                                                     | client ✔ (rename `login-form.client.tsx`)                                                                                                              | Form state, submit, errors.                            |
| `app/(app)/[...section]/page.tsx`          | server                                                     | server ✔                                                                                                                                               |                                                        |
| `components/states/*`                      | server                                                     | server ✔ (`ErrorState` gets a client "Try again" leaf)                                                                                                 |                                                        |
| `app/providers.tsx` (QueryClient, Toaster) | client, wraps `<body>`                                     | client, **moved into the signed-in layout**                                                                                                            | `/login` needs neither.                                |
| `components/ui/*`                          | mixed (Base UI parts are client)                           | as shipped                                                                                                                                             | Primitives decide for themselves.                      |

## How server data and client interactivity meet — decided: (a), ADR-008

The options that were weighed; (a) was chosen.

### (a) Server loaders + TanStack Query prefetch/hydrate — **chosen, as a hybrid (ADR-008)**

The server page fetches the first page (or the record) and puts it into a per-request TanStack
Query cache; `<HydrationBoundary>` hands it to the client, which owns it from then on ("load
more", filters, refetch after a mutation). Read-only screens that never change on the client
(document view, statement, trial balance) skip TanStack entirely: pure Server Components, and a
`router.refresh()` after a command. Mutations go through the existing `/api/backend` proxy.

### (b) Server loaders + Server Actions for mutations + `router.refresh()`/revalidation

No client cache at all. Every mutation is a Server Action that calls Spring and re-renders the page
in the same response (`server-actions.md` → "A single response carries data and UI").

### (c) Server first page, client TanStack for load-more/filters, proxy for mutations

Like (a) without hydration: page 1 arrives as props, later pages live in TanStack.

### Comparison for Oakebase

|                                      | (a) hydrate (chosen)                                                                                         | (b) Server Actions                                                                                                                                                                                   | (c) props + client pages                                                 |
| ------------------------------------ | ------------------------------------------------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------ |
| **Requests, list page first view**   | 1 HTML; server calls Spring in parallel (`/me`, list)                                                        | same                                                                                                                                                                                                 | same                                                                     |
| **"Load more"**                      | 1 proxy call, rows append                                                                                    | awkward: an action per page (actions are **dispatched one at a time**, and the docs advise against using them to fetch), or a `?cursor=` navigation that re-renders the page and shows only one page | 1 proxy call, but page 1 (props) and pages 2+ (cache) live in two places |
| **After a mutation**                 | 1 proxy call + refetch of the invalidated keys (+ `router.refresh()` if server parts show the change)        | 1 action call; the response carries the re-rendered page                                                                                                                                             | 1 proxy call + invalidate + `router.refresh()` to redo page 1            |
| **Client JS**                        | + TanStack Query (already in the scaffold)                                                                   | smallest (no query library)                                                                                                                                                                          | same as (a)                                                              |
| **Idempotency-Key**                  | created once per intent in the mutation hook, sent as a header through the proxy                             | created once per intent on the client, passed to the action, sent by the action                                                                                                                      | same as (a)                                                              |
| **ETag / If-Match**                  | `version` is in every master-data view (`ETag` = `"<version>"`), passed as a prop; the hook sends `If-Match` | hidden field / action argument                                                                                                                                                                       | same as (a)                                                              |
| **Errors**                           | typed `ApiError` through the proxy, same on every call                                                       | must be returned as values (`useActionState`); a thrown error hits an error boundary                                                                                                                 | same as (a)                                                              |
| **Session refresh**                  | `proxy.ts` refreshes for page loads **and** proxy calls (ADR-009) — one place                                | `proxy.ts` for page loads; actions can also set cookies                                                                                                                                              | same as (a)                                                              |
| **Cache isolation per organization** | query keys include `organizationId`; server cache is per request; clear on switch / sign-out                 | nothing cached on the client except the router's per-URL payloads                                                                                                                                    | same as (a), plus the props copy                                         |
| **Deploy-time behaviour**            | stable                                                                                                       | action IDs change between builds → "Failed to find Server Action" for open tabs after a deploy (`server-actions.md` → Deployment)                                                                    | stable                                                                   |
| **What the scaffold needs**          | server API client, hydration helper, key conventions                                                         | remove TanStack + client mutations; add an actions layer that duplicates the proxy's header handling                                                                                                 | server API client, key conventions                                       |

**Why (a):** one owner per piece of data (the query cache for anything interactive, the server
render for anything read-only), "load more" works without contortions, every call — read or
write — goes through one typed path with one error model, and the proxy we already have stays the
single door to Spring. Server Actions (b) would add a second mutation path whose benefits
(no client JS for forms) matter little for an ERP where forms are interactive anyway.

**What would change my mind:** if most screens turn out to be read-only reports, (b)'s smaller
JavaScript wins; if "load more" is dropped in favour of page links, (b) also becomes simpler.

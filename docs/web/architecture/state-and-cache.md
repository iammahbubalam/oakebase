# State and cache

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`). Assumes ADR-008 option (a) and ADR-012 URL organization.

## Four kinds of state, four homes

| Kind            | Example                                                            | Lives in                                                                                                             | Never in                                                      |
| --------------- | ------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------- |
| **Server data** | products, an order, `/me`                                          | the server render (read-only views) **or** the TanStack Query cache (interactive) — one of the two per piece of data | `useState`, context, a global store, `localStorage` (rule D2) |
| **URL state**   | filters, search, sort, tab, date range, the organization (ADR-012) | the URL, parsed with a schema                                                                                        | component state (it would be lost on refresh)                 |
| **Form state**  | the draft of a new order                                           | react-hook-form inside the form component                                                                            | the query cache, the URL                                      |
| **UI state**    | a dialog is open, a row is expanded                                | the component that owns it, lifted only as far as it is shared                                                       | context (unless shell-wide, e.g. sidebar collapsed)           |

There is **no global client store** (no Redux/Zustand). Nothing in Oakebase needs one: server data
has the query cache, navigation state has the URL.

Browser storage holds only non-sensitive preferences (rule F12): e.g. "sidebar collapsed". Never
business data, never tokens, never the organization (ADR-012).

## Query keys

One factory per feature, in `features/<x>/queries.ts`. Inline key arrays are not allowed (review;
a lint rule later if it slips).

```ts
export const productKeys = {
  all: (orgId: string) => ["org", orgId, "catalog", "products"] as const,
  list: (orgId: string, params: ProductListParams) =>
    [...productKeys.all(orgId), "list", params] as const,
  detail: (orgId: string, id: string) =>
    [...productKeys.all(orgId), "detail", id] as const,
};
```

- Organization-scoped data starts `["org", orgId, <feature>, …]`; global data (UoMs, tax codes)
  starts `["global", …]`.
- The parameters object is the parsed URL filters — the same object the server loader used, so
  server prefetch and client read share one key (TanStack guide: "The server and Client Component
  must use the same query key").

## Staleness and invalidation — stated per query and per mutation (rule D8)

| Data                                     | Fresh for                           | Refetched when                             | Invalidated by                                                                       |
| ---------------------------------------- | ----------------------------------- | ------------------------------------------ | ------------------------------------------------------------------------------------ |
| `/me` (session)                          | the request (server, `React.cache`) | every page request                         | sign-in / sign-out (full reload)                                                     |
| Master-data lists (products, customers…) | 30 s                                | remount after stale, user asks             | any create/update/archive/activate in the same feature and organization              |
| Master-data detail                       | until invalidated                   | after its own mutation                     | its update/archive/activate                                                          |
| Global lists (UoMs, tax codes)           | 5 min                               | rarely change                              | their own create/update                                                              |
| Documents (orders, invoices…)            | 0 s (always check on mount)         | remount, after any command on the document | commands on it; commands on documents it links to (a delivery invalidates its order) |
| Stock and ledger reads                   | 0 s                                 | remount                                    | any stock/ledger-writing command in the same organization                            |

Defaults: queries retry **once** on network/5xx, never on 4xx; no refetch on window focus (an ERP
screen should not jump while someone reads it); mutations **never** retry automatically (rule E5).

## Cache reset rules

| Event                                     | What happens                                                            |
| ----------------------------------------- | ----------------------------------------------------------------------- |
| Sign-out, or a 401 after a failed refresh | full page reload → the whole cache and every component's state are gone |
| Organization switch                       | `queryClient.clear()` then navigate to the new organization's URL       |
| Server render                             | a **new QueryClient per request**; never shared between users           |

## Server cache

**None for Oakebase data.** Every read depends on who is asking and must reflect the latest
committed state. Concretely:

- Cache Components (`cacheComponents`) stays **off** for V1 (ADR-024). With it off, server `fetch`
  is not cached by default (`caching-without-cache-components.md`: "By default, `fetch` requests are
  not cached"); our clients also pass `cache: "no-store"` explicitly.
- No `'use cache'`, no `unstable_cache`, no `revalidate` on any authenticated read (rule F9).
- Allowed server "cache": `React.cache` for de-duplicating within **one** request (e.g. `/me`).
- The Next.js **client router cache** keeps RSC payloads of visited pages briefly. After a mutation
  that changes what a server-rendered page shows, call `router.refresh()`.

## Optimistic updates

None on business documents, money or stock (rule E4). Success is shown after the backend confirms.
Optimistic UI only for harmless UI state, with owner approval.

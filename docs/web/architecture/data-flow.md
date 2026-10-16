# Data flow

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`) — written for option (a) of ADR-008
(`server-client-boundary.md`). If the owner picks (b) or (c), the "interactive read" and "write"
paths change; the rest stands.

The one sentence: **data enters through exactly three doors, each with one owner.**

```
Browser                      Next.js server (web/)                          Spring (core/)
───────                      ─────────────────────                          ──────────────
  │  1. page request  ───►  proxy.ts  (refresh session if needed)
  │                          │
  │                          ▼
  │                         page.tsx ──► feature loader ──► server API client ──Bearer──► /api/v1/…
  │  ◄── HTML + RSC payload (server-rendered rows, minimal props, dehydrated query state)
  │
  │  2. "load more" / filter ──► /api/backend/api/v1/…  (proxy route) ─────Bearer──► /api/v1/…
  │  ◄──────────────────────────────────── typed JSON (or ApiError)
  │
  │  3. submit a form ──────► /api/backend/api/v1/…  + Idempotency-Key + If-Match ──► /api/v1/…
  │  ◄──────────────────────── confirmed response → invalidate keys → router.refresh()
```

## 1. Read, initial (server)

```
page.tsx (server)
  ├─ const org = await resolveOrganization(params)          ← ADR-012
  ├─ start in parallel:  getSession()  loadProductsPage(org)  loadCategories(org)
  │                        │                 │
  │                        ▼                 ▼
  │                  data/session       features/catalog/products/loaders.ts
  │                  (React.cache,        └─ serverApi.GET("/api/v1/products", {organizationId, limit})
  │                   one /me per          └─ map ProductView → ProductRow (only the columns shown)
  │                   request)
  └─ render: <ProductTable rows={…}/>  <ProductsLoadMore orgId=… initial={dehydrated}/>
```

- **Server API client** (`data/api/server.ts`, `server-only`): `openapi-fetch` with `baseUrl =
OAKEBASE_API_URL`, reads the access token from the cookie, sets `Authorization`, forwards
  `X-Correlation-Id`, sets `cache: "no-store"` and a timeout. Server Components call **Spring
  directly**, never our own `/api/backend` (Next docs, `backend-for-frontend.md` → Caveats).
- **Loaders** return the minimum the page renders (rule C7). The mapper that picks the fields is
  named and unit-tested.
- **Nothing is cached across requests on the server.** Every Oakebase read is per user and per
  organization, and must be fresh (see `state-and-cache.md` → "Server cache").

## 2. Read, interactive (client)

```
client island (*.client.tsx)
  └─ useInfiniteQuery(productListOptions(orgId))        key: ["org", orgId, "catalog", "products", "list", params]
       └─ browserApi.GET("/api/v1/products", {organizationId, cursor, limit})
            └─ fetch("/api/backend/api/v1/products?…")      same-origin, cookies sent automatically
                 └─ route handler: add Bearer (refreshed by proxy.ts), forward, return JSON + status
```

The server prefetched page 1 into the same key, so the island renders immediately and only fetches
when the user asks for more, changes a filter, or a mutation invalidates the key.

## 3. Write (client → proxy → Spring)

```
form submit
  ├─ useProductMutation():
  │    idempotencyKey  = created once when the form opens (reused on every retry of THIS submit)
  │    If-Match        = "\"" + version + "\""  (for PUT on master data)
  │    retry           = never automatic
  ├─ browserApi.PUT("/api/v1/products/{id}", body, headers)
  │    └─ /api/backend → Spring
  ├─ success  → invalidate exactly what became stale (productKeys.detail(id), productKeys.list(org))
  │             → router.refresh() if server-rendered parts show the change → success message
  └─ failure  → ApiError → category (errors-and-recovery.md): field errors onto the form,
                412 reload prompt, 409 business message, 428 = our bug (report), 5xx with correlationId
```

Why the key is created per **intent** and not per request: if the network drops after Spring
committed the order, the user presses "Save" again; the same key makes Spring return the stored
response instead of creating a second order (spec §13.2). A key per request would create two.

## The API layer's responsibilities

| Concern             | Server API client                                                     | Browser API client                                           | `/api/backend` proxy route                             |
| ------------------- | --------------------------------------------------------------------- | ------------------------------------------------------------ | ------------------------------------------------------ |
| Auth                | reads `oke_at` cookie, sets `Authorization`                           | none (cookies travel automatically)                          | reads `oke_at`, sets `Authorization`; never exposes it |
| Session refresh     | no — done by `proxy.ts` before render (ADR-009)                       | no                                                           | no — done by `proxy.ts` (ADR-009)                      |
| Correlation id      | generates/forwards `X-Correlation-Id`                                 | reads it from error bodies                                   | forwards both ways                                     |
| Error normalization | non-2xx → `ApiError` (`data/api/errors.ts`)                           | same                                                         | passes status + body through unchanged                 |
| Serialization       | JSON; types from `schema.d.ts`                                        | same                                                         | streams the body                                       |
| Cancellation        | request-scoped                                                        | TanStack passes an `AbortSignal`; stale requests are dropped | aborts upstream when the client disconnects            |
| Retry               | none (a render fails fast into `error.tsx`)                           | queries: once on network/5xx, never on 4xx; mutations: never | none                                                   |
| Timeout             | yes (`AbortSignal.timeout`, value in W-007)                           | browser default                                              | yes, to Spring                                         |
| De-duplication      | `React.cache` per request (e.g. one `/me`)                            | TanStack de-duplicates by key                                | —                                                      |
| Telemetry           | logs correlation id + status on failure (no tokens, no personal data) | reports per ADR-017                                          | —                                                      |

## Cache identity

**Cache identity = organization + user session + resource + parameters.** A wrong key is a
**data-isolation bug**, not a performance bug: two organizations' products under one key means
organization B's screen can show organization A's rows.

- Every organization-scoped key starts `["org", orgId, …]`, built by the feature's key factory
  (never inline arrays).
- Global data (units of measure, tax codes) uses `["global", …]`.
- The user session is not in the key: the whole cache is **dropped** on sign-out (full page
  reload) and on organization switch (`queryClient.clear()` + navigation) — so no key survives a
  change of user or organization.
- On the server, a new QueryClient per request (TanStack guide: "Create a new query client for each
  server render"), so nothing leaks between users.

## Stale data and conflicts

| Situation                                                          | Policy                                                                                                                                           |
| ------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------ |
| List after someone else created a row                              | Fresh for 30 s; refetch on remount and after our own mutations. No polling (none is needed for V1 — ADR-016 may change it for a counter screen). |
| Editing a master-data record someone else changed                  | `If-Match` → 412 → "changed by someone else — reload"; the form keeps the user's input until they choose. Never overwrite silently (rule E2).    |
| Command on a document that changed state (order already confirmed) | Business 409 (`SALES.SALES_ORDER_NOT_DRAFT`…); show the message and reload the document.                                                         |
| Replayed Idempotency-Key still in flight                           | 409 `COMMON.IDEMPOTENCY_KEY_CONFLICT` → wait and retry **with the same key**.                                                                    |
| Lock contention                                                    | 503 `COMMON.CONCURRENT_CONTENTION` → "busy, try again", same key.                                                                                |

## Race protection

| Race                                             | Protection                                                                                                                                                                                               |
| ------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Rapid filter changes                             | Each filter value is part of the key; TanStack shows the latest key's data and aborts superseded requests. No `setState` after `await`.                                                                  |
| Route change mid-request                         | Server: the navigation abandons the old render. Client: queries unmount/abort.                                                                                                                           |
| Double submit (double-click, Enter twice)        | Submit disabled while pending **and** one Idempotency-Key per intent — the second request, if it escapes, replays.                                                                                       |
| Two tabs submitting the same form                | Each tab opened its own form → its own key → two documents. That is two intents; the backend's business rules (stock, credit, remaining quantity) protect correctness. Shown in the UI as two documents. |
| Two tabs, different organizations                | ADR-012: with the organization in the URL, each tab is isolated; with a cookie/localStorage, the last switch wins for both — which is why the URL is recommended.                                        |
| Organization switch while a request is in flight | The switch clears the cache and navigates; late responses land in a cache that no longer has their key.                                                                                                  |

## Waterfalls vs parallel

- A page starts every independent loader before awaiting any (`Promise.all`, or separate
  `<Suspense>` boundaries). Only true dependencies wait (the sales-order **lines** need the order).
- Session and organization resolution are the only things every page awaits first; both are one
  cheap `/me` (cached per request) and a param read.
- Names for ids (customer name on an order, product name on a line) come **with** the documents
  (core plan 19b, resolved in batches by the backend). A page never issues one request per row.

## Streaming

- Page-level `loading.tsx` for the first paint of each module.
- `<Suspense>` around slower, independent sections (a customer's statement under their header),
  with a skeleton the same size as the content (no layout shift).
- Errors mid-stream are caught by the segment's `error.tsx`.

## URL state

Filters, search, sort, the selected tab and the date range live in the **URL** (rule D4): they
survive refresh, back/forward and sharing. Each page parses `searchParams` with a schema
(`features/<x>/schemas.ts`) — the URL is untrusted input (`data-security.md` → "Validating client
input"). The **cursor is not in the URL**: "load more" is transient, and a cursor must never be
built or edited (rule D9).

Never: a random `fetch()` in a component, a hand-made transformation, a global store, a business
rule re-implemented in the browser.

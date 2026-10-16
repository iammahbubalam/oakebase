# W-012 — Query client, key conventions and server-to-client hydration

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Data architecture

## Objective

Set up TanStack Query the way Next 16 documents it, with organization-scoped keys and a helper that hands server-fetched data to the client cache.

## Context

Q-01 option (a). The scaffold has a QueryClient but no key convention, no hydration, and the provider wraps `/login` too.

## Scope

- `data/query/client.ts`: new client per server render, one per browser; defaults (queries retry once on network/5xx, never 4xx; no refetch on focus; mutations never retry)
- `data/query/keys.ts`: `orgKey(orgId, …)`, `globalKey(…)` builders; features build on them
- `data/query/hydrate.ts`: server helper that prefetches with the **server** client and returns dehydrated state; `<HydrationBoundary>` usage documented
- provider moved into the signed-in layout
- `queryClient.clear()` exposed for the organization switch

## Non-goals

- feature queries (each feature task)

## Depends on

W-007.

## Backend endpoints

n/a (infrastructure).

## Business rules

n/a.

## Server / client

Provider is a client component wrapping `{children}` in the signed-in layout only.

## Data flow

Door 1 → hydration → door 2 (`data-flow.md`).

## States

Hydrated data renders with no loading state on first paint.

## Security

New QueryClient per server request — nothing shared between users (TanStack guide).

## Performance

Measure the signed-in shell's JS before/after (TanStack is already in the bundle).

## Accessibility

n/a.

## Files

- add `src/data/query/{client,keys,hydrate}.ts` (+ tests)
- change `src/app/providers.tsx` → `src/components/shell/query-provider.client.tsx`
- change signed-in layout

## Acceptance

- a demo query prefetched on the server renders without a client request (Network tab shows none)
- keys without an organization cannot be built for org-scoped features (type-level)

## Tests

Unit: key builders; a component test that hydrated data renders without calling the query function.

## Manual check

Covered through W-027 (Products list): open the list → DevTools Network shows **no** `/api/backend/…/products` request on first load; click "Load more" → exactly one.

## Risks

If Q-01 = (b), this task is replaced by a Server Actions task.

## Open questions

Q-01 → decided, ADR-008

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `data/query/client.ts` (`makeQueryClient` defaults: 30 s fresh, one retry only for
transient errors, no focus refetch, mutations never retry, pending queries dehydrate;
`getQueryClient`: new per server render, one per tab), `keys.ts` (`orgKey`, `globalKey`,
`AppQueryKey` — a bare key does not type-check, proven), `hydrate.ts` (`prefetched()`, server-only,
own client per call). The provider moved into the signed-in layout
(`components/shell/query-provider.client.tsx`); the toaster stays in the root layout
(`toaster.client.tsx`); `app-providers.client.tsx` removed. Tests: hydrated data renders without
calling the browser's query function; another organization's prefetch is not served under this
key. The Network-tab check comes with W-027 (first real prefetched list). The shell's JS was not
measured: Next 16's build output no longer prints route sizes — W-077 adds the budget script.

# W-014 — Cursor list pattern: server first page + load more

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Data architecture

## Objective

One way to show any `{items, nextCursor}` list: first page from the server, more on request, never building a cursor.

## Context

`use-cursor-list.ts` exists and is correct, but nothing ties it to server prefetch or to organization keys.

## Scope

- `data/query/cursor-list.ts`: infinite query options from a feature's list function; `initialPageParam: undefined`; `getNextPageParam: last.nextCursor ?? undefined`
- server prefetch of page 1 via W-012's helper (same key)
- a stale or foreign cursor (`COMMON.INVALID_CURSOR`, 400) restarts the list from the top

## Non-goals

- the table UI (W-018)
- old-shape lists (sales orders etc. — core plan 18d)

## Depends on

W-012.

## Backend endpoints

Every list returning `CursorPage*` (31 today, `api-inventory.md`).

## Business rules

Limit default 50, max 200; opaque cursor; no total count.

## Server / client

Server prefetch; client infinite query.

## Data flow

Door 1 + door 2.

## States

first load (none — hydrated), loading more (footer spinner), end of list (no button), error on load more (keep rows, retry).

## Security

Cursors are opaque and tagged per list by the backend.

## Performance

50 rows per page; no virtualization unless measured (W-018).

## Accessibility

"Load more" is a real button; new rows announced politely ("50 more products loaded").

## Files

- move/replace `src/data/query/use-cursor-list.ts` → `cursor-list.ts` (+ tests)

## Acceptance

- page 1 renders without a client request
- load more appends; the end hides the button
- an `INVALID_CURSOR` restarts cleanly

## Tests

Unit: page-param logic; component test with a stubbed list function over 3 pages.

## Manual check

Covered in W-027: create 60 products (API or UI) → the list shows 50 → _Load more_ → 10 more, button disappears.

## Risks

none

## Open questions

Q-01 → decided, ADR-008

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `data/query/cursor-list.ts` replaces `use-cursor-list.ts`: `cursorListOptions` (same
options on server and browser, only `AppQueryKey`), `prefetchCursorList` (page 1 on the server),
`useCursorList` (rows, `hasMore`, `loadMore`, `lastPageSize` for the announcement, first-page
`error` vs `loadMoreError`). `COMMON.INVALID_CURSOR` resets the list to the top. Tests over three
pages: load more to the end; server page 1 hydrates with no browser request and "load more" makes
exactly one; a failed load-more keeps the rows (after one automatic retry, it is transient); an
invalid cursor restarts cleanly.

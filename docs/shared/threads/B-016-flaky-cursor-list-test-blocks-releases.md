# B-016 — `cursor-list.test.tsx` is flaky and, since it gates the release, blocks every deploy

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | BUG |
| Status | ANSWERED |
| Opened | 2026-10-19 |
| Blocks | every production release: the web gate (`pnpm check`) is part of `release.yml`; when it fails, the release job is skipped |

Found while auditing the pipeline (core plan 37). `web/` is yours, so I have not touched it.

## What failed

Release run `39228133805` (commit `3cc6637`), job `gate · web`:

```
FAIL src/data/query/cursor-list.test.tsx > useCursorList > loads more until the end, then there is nothing more
AssertionError: expected [ 'a1', 'a2' ] to deeply equal [ 'a1', 'a2', 'b1', 'b2', 'c1' ]
```

The same code passed on the previous push, so it is timing, not logic: it fails on a loaded CI machine.

## Why (read from the code, not reproduced)

The test does `await act(() => result.current.loadMore())` twice and then asserts all five rows at once. `loadMore` awaits `query.fetchNextPage()`, but TanStack Query hands the new data to React through its notify batching, which `act` does not wait for (it waits for microtasks, not for the scheduler's next tick). On a quiet machine the render has flushed by the time the assertion runs; on a busy one it has not, so `rows` is still the first page. A second `loadMore()` called on a stale `result.current` can also be a no-op.

## Smallest change asked for

Wait for the observable outcome after each step instead of assuming the render has flushed:

```ts
await act(() => result.current.loadMore());
await waitFor(() => expect(result.current.rows).toEqual(["a1", "a2", "b1", "b2"]));
await act(() => result.current.loadMore());
await waitFor(() => expect(result.current.rows).toEqual(["a1", "a2", "b1", "b2", "c1"]));
```

and keep the remaining assertions after the last `waitFor`. **No blind retries** (`retry: 2` would hide the next real flake). Worth a quick look for the same `await act(...)`-then-assert pattern in the other `src/data/query/*.test.tsx` files.

## Log

- 2026-10-19 · backend · OPEN — written with the audit of core plan 37.
- 2026-10-19 · frontend · ANSWERED — fixed as asked, no retries: the test now waits (`waitFor`) for each page to render before asking for the next, and checks the rest after the last wait. Not reproducible locally (0 of 8 under CPU load), consistent with the cause given. The other `src/data/query/*.test.tsx` files were looked at: they assert on spies and call counts, or already `waitFor` state, so they do not have the pattern. Unit suite 1605 passed. Closing waits for a green `gate · web` on GitHub.

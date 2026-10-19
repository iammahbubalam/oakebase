import { HydrationBoundary, QueryClientProvider } from "@tanstack/react-query";
import { act, cleanup, renderHook, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { testQueryClient } from "@test/query-client";
import {
  nextCursorOf,
  prefetchCursorList,
  useCursorList,
  type CursorPage,
  type FetchPage,
} from "./cursor-list";
import { prefetched } from "./hydrate";
import { orgKey } from "./keys";

const key = orgKey("o1", "catalog", "products", "list", {});

// Three pages: a1 a2 | b1 b2 | c1 — cursors are opaque strings the "backend" hands out.
const pages: Record<string, CursorPage<string>> = {
  start: { items: ["a1", "a2"], nextCursor: "opaque-1" },
  "opaque-1": { items: ["b1", "b2"], nextCursor: "opaque-2" },
  "opaque-2": { items: ["c1"], nextCursor: null },
};
const backend: FetchPage<string> = async (cursor) => pages[cursor ?? "start"]!;

function setup(fetchPage: FetchPage<string>, state?: unknown) {
  const client = testQueryClient();
  return renderHook(() => useCursorList(key, fetchPage, 2), {
    wrapper: ({ children }) => (
      <QueryClientProvider client={client}>
        <HydrationBoundary state={state as never}>{children}</HydrationBoundary>
      </QueryClientProvider>
    ),
  });
}

describe("page params", () => {
  it("continue from the backend's cursor and stop at null", () => {
    expect(nextCursorOf({ items: [], nextCursor: "x" })).toBe("x");
    expect(nextCursorOf({ items: [], nextCursor: null })).toBeUndefined();
  });
});

describe("useCursorList", () => {
  afterEach(cleanup);

  it("loads more until the end, then there is nothing more", async () => {
    const fetchPage = vi.fn(backend);
    const { result } = setup(fetchPage);
    await waitFor(() => expect(result.current.rows).toEqual(["a1", "a2"]));
    expect(result.current.hasMore).toBe(true);

    // React Query tells React about new data on a timer after the fetch settles, so `act` can return before the rows are
    // rendered (it did, on a slower CI runner). Wait for each page to show before asking for the next one.
    await act(() => result.current.loadMore());
    await waitFor(() => expect(result.current.rows).toEqual(["a1", "a2", "b1", "b2"]));
    await act(() => result.current.loadMore());
    await waitFor(() => expect(result.current.rows).toEqual(["a1", "a2", "b1", "b2", "c1"]));
    expect(result.current.hasMore).toBe(false);
    expect(result.current.lastPageSize).toBe(1);
    expect(fetchPage.mock.calls.map(([cursor]) => cursor)).toEqual([undefined, "opaque-1", "opaque-2"]);
  });

  it("shows the server's first page without a browser request", async () => {
    const state = await prefetched((client) => prefetchCursorList(client, key, backend, 2));
    const fetchPage = vi.fn(backend);
    const { result } = setup(fetchPage, state);
    expect(result.current.rows).toEqual(["a1", "a2"]);
    expect(fetchPage).not.toHaveBeenCalled();
    await act(() => result.current.loadMore());
    expect(fetchPage).toHaveBeenCalledTimes(1);
    expect(fetchPage).toHaveBeenCalledWith("opaque-1", 2);
  });

  it("keeps loaded rows when loading more fails", async () => {
    const fetchPage = vi.fn(async (cursor: string | undefined) => {
      if (cursor) throw ApiError.network(new TypeError("fetch failed"));
      return pages.start!;
    });
    const { result } = setup(fetchPage);
    await waitFor(() => expect(result.current.rows).toHaveLength(2));
    await act(() => result.current.loadMore()); // a transient failure is retried once, then shown
    await waitFor(() => expect(result.current.loadMoreError).toMatchObject({ category: "network" }));
    expect(result.current.rows).toEqual(["a1", "a2"]);
    expect(result.current.error).toBeNull();
  });

  it("restarts from the top when the backend no longer accepts the cursor", async () => {
    let rejectCursor = true;
    const fetchPage = vi.fn(async (cursor: string | undefined) => {
      if (cursor && rejectCursor) {
        rejectCursor = false;
        throw new ApiError(400, { code: "COMMON.INVALID_CURSOR" });
      }
      return pages[cursor ?? "start"]!;
    });
    const { result } = setup(fetchPage);
    await waitFor(() => expect(result.current.rows).toHaveLength(2));
    await act(() => result.current.loadMore());
    await waitFor(() =>
      expect(fetchPage.mock.calls.map(([c]) => c)).toEqual([undefined, "opaque-1", undefined]),
    );
    expect(result.current.rows).toEqual(["a1", "a2"]);
    expect(result.current.loadMoreError).toBeNull();
  });

  it("a server prefetch that fails throws — an empty list must never stand in for an error", async () => {
    const failing: FetchPage<string> = async () => {
      throw ApiError.network(new TypeError("fetch failed"));
    };
    await expect(prefetched((client) => prefetchCursorList(client, key, failing))).rejects.toMatchObject({
      category: "network",
    });
  });
});

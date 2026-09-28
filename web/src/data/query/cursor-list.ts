import {
  infiniteQueryOptions,
  useInfiniteQuery,
  useQueryClient,
  type InfiniteData,
  type QueryClient,
} from "@tanstack/react-query";
import { isApiError } from "@/data/api/errors";
import type { AppQueryKey } from "./keys";

/**
 * The backend's one list shape (core plan 18): `{ items, nextCursor }`. The cursor is opaque — pass
 * it back as it came, never build, parse or store it (rule D9). No total count exists.
 */
export type CursorPage<T> = { items: T[]; nextCursor: string | null };

/** One page request. The area's list function passes both to its endpoint. */
export type FetchPage<T> = (cursor: string | undefined, limit: number) => Promise<CursorPage<T>>;

/** 50 rows a page: the backend's default; its maximum is 200. */
export const PAGE_SIZE = 50;

/**
 * Query options for a cursor list. The same options run on the server (with the server loader, to
 * prefetch page 1 — `prefetchCursorList`) and in the browser (with the browser client, for "load
 * more"): same key, so the first page is never fetched twice.
 */
export function cursorListOptions<T>(
  queryKey: AppQueryKey,
  fetchPage: FetchPage<T>,
  limit: number = PAGE_SIZE,
) {
  return infiniteQueryOptions({
    queryKey,
    queryFn: ({ pageParam }) => fetchPage(pageParam, limit),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: nextCursorOf,
  });
}

export function nextCursorOf<T>(last: CursorPage<T>): string | undefined {
  return last.nextCursor ?? undefined;
}

/**
 * Server side: page 1 into the given client, to be dehydrated with `prefetched()` (W-012). It
 * **throws** when the page cannot be loaded (TanStack's `prefetch*` would swallow the error and the
 * list would look empty), so the page's `attempt()` shows the error instead.
 */
export async function prefetchCursorList<T>(
  client: QueryClient,
  queryKey: AppQueryKey,
  fetchPage: FetchPage<T>,
  limit: number = PAGE_SIZE,
): Promise<void> {
  await client.fetchInfiniteQuery(cursorListOptions(queryKey, fetchPage, limit));
}

/**
 * A cursor list in the browser: every loaded row, whether more exist, and `loadMore`. A failed
 * "load more" keeps the rows already shown (rule G4). A cursor the backend no longer accepts
 * (`COMMON.INVALID_CURSOR` — e.g. after a deploy) restarts the list from the top.
 */
export function useCursorList<T>(queryKey: AppQueryKey, fetchPage: FetchPage<T>, limit: number = PAGE_SIZE) {
  const queryClient = useQueryClient();
  const query = useInfiniteQuery(cursorListOptions(queryKey, fetchPage, limit));
  const rows = query.data?.pages.flatMap((page) => page.items) ?? [];

  async function loadMore() {
    const result = await query.fetchNextPage();
    if (isApiError(result.error) && result.error.code === "COMMON.INVALID_CURSOR") {
      await queryClient.resetQueries({ queryKey, exact: true });
    }
  }

  return {
    rows,
    /** Rows of the last page loaded — for "50 more products loaded" announcements. */
    lastPageSize: lastPage(query.data)?.items.length ?? 0,
    hasMore: query.hasNextPage,
    loadMore,
    isLoadingFirstPage: query.isPending,
    isLoadingMore: query.isFetchingNextPage,
    /** The first page failed: show the error state. */
    error: query.isError && rows.length === 0 ? query.error : null,
    /** "Load more" failed: keep the rows, show a retry in the footer. */
    loadMoreError: query.isFetchNextPageError ? query.error : null,
  };
}

function lastPage<T>(data: InfiniteData<CursorPage<T>> | undefined) {
  return data?.pages[data.pages.length - 1];
}

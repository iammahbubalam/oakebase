"use client"; // TanStack Query hook

import { useInfiniteQuery, type QueryKey } from "@tanstack/react-query";

/**
 * The backend's one list shape (core plan 18, spec §13.1): `{ items, nextCursor }`. The cursor is
 * opaque — pass it back as-is, never build or parse it.
 */
export type CursorPage<T> = { items: T[]; nextCursor: string | null };

/**
 * Pages through any list endpoint. `fetchPage(cursor)` must call the endpoint with `cursor` (and
 * `limit`) and return its page. Returns every loaded row flattened, plus `fetchNextPage` for a
 * "load more" button or infinite scroll.
 */
export function useCursorList<T>(
  queryKey: QueryKey,
  fetchPage: (cursor: string | undefined) => Promise<CursorPage<T>>,
  options?: { enabled?: boolean },
) {
  const query = useInfiniteQuery({
    queryKey,
    queryFn: ({ pageParam }) => fetchPage(pageParam),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    enabled: options?.enabled ?? true,
  });
  const items = query.data?.pages.flatMap((p) => p.items) ?? [];
  return { ...query, items };
}

import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { batchesKeys } from "./keys";
import { toBatchRow, type BatchRow } from "./mappers";

async function loadBatchesPage(
  productId: string,
  includeInactive: boolean,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<BatchRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/inventory/batches", {
      params: {
        query: {
          productId,
          includeInactive,
          cursor,
          limit,
        },
      },
    }),
  );
  return { items: page.items.map(toBatchRow), nextCursor: page.nextCursor };
}

export async function loadBatchesScreen(
  organizationId: string,
  productId: string,
  includeInactive: boolean = false,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(
      client,
      batchesKeys.list(organizationId, productId, includeInactive),
      (cursor, limit) => loadBatchesPage(productId, includeInactive, cursor, limit),
    ),
  );
}

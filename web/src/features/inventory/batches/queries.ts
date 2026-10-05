import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toBatchRow, type BatchRow } from "./mappers";

export function fetchBatchesPage(productId: string, includeInactive: boolean = false): FetchPage<BatchRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/inventory/batches", {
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
    return {
      items: page.items.map(toBatchRow),
      nextCursor: page.nextCursor,
    };
  };
}

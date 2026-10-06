import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toPurchaseOrderRow, type POStatus, type PurchaseOrderRow } from "./mappers";

export function fetchPurchaseOrdersPage(
  organizationId: string,
  status?: POStatus,
): FetchPage<PurchaseOrderRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/purchase-orders", {
        params: {
          query: {
            organizationId,
            status,
            cursor,
            limit,
          },
        },
      }),
    );
    return {
      items: page.items.map(toPurchaseOrderRow),
      nextCursor: page.nextCursor,
    };
  };
}

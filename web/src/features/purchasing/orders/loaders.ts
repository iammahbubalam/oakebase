import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { purchasingKeys } from "./keys";
import {
  toPurchaseOrderDetail,
  toPurchaseOrderRow,
  type POStatus,
  type PurchaseOrderDetail,
  type PurchaseOrderRow,
} from "./mappers";

async function loadPurchaseOrdersPage(
  organizationId: string,
  status: POStatus | undefined,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<PurchaseOrderRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/purchase-orders", {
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
  return { items: page.items.map(toPurchaseOrderRow), nextCursor: page.nextCursor };
}

export async function loadPurchaseOrdersScreen(
  organizationId: string,
  status?: POStatus,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, purchasingKeys.list(organizationId, status), (cursor, limit) =>
      loadPurchaseOrdersPage(organizationId, status, cursor, limit),
    ),
  );
}

export async function loadPurchaseOrderDetail(id: string): Promise<PurchaseOrderDetail> {
  const view = await unwrap(
    serverApi.GET("/api/v1/purchase-orders/{id}", {
      params: { path: { id } },
    }),
  );
  return toPurchaseOrderDetail(view);
}

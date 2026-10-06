import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { receiptsKeys } from "./keys";
import {
  toGoodsReceiptDetail,
  toGoodsReceiptRow,
  type GoodsReceiptDetail,
  type GoodsReceiptRow,
} from "./mappers";

async function loadGoodsReceiptsPage(
  organizationId: string,
  filters:
    | {
        branchId?: string;
        warehouseId?: string;
        supplierId?: string;
        purchaseOrderId?: string;
        from?: string;
        to?: string;
      }
    | undefined,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<GoodsReceiptRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/goods-receipts", {
      params: {
        query: {
          organizationId,
          branchId: filters?.branchId,
          warehouseId: filters?.warehouseId,
          supplierId: filters?.supplierId,
          purchaseOrderId: filters?.purchaseOrderId,
          from: filters?.from,
          to: filters?.to,
          cursor,
          limit,
        },
      },
    }),
  );
  return { items: page.items.map(toGoodsReceiptRow), nextCursor: page.nextCursor };
}

export async function loadGoodsReceiptsScreen(
  organizationId: string,
  filters?: {
    branchId?: string;
    warehouseId?: string;
    supplierId?: string;
    purchaseOrderId?: string;
    from?: string;
    to?: string;
  },
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, receiptsKeys.list(organizationId, filters), (cursor, limit) =>
      loadGoodsReceiptsPage(organizationId, filters, cursor, limit),
    ),
  );
}

export async function loadGoodsReceiptDetail(id: string): Promise<GoodsReceiptDetail> {
  const view = await unwrap(
    serverApi.GET("/api/v1/goods-receipts/{id}", {
      params: { path: { id } },
    }),
  );
  return toGoodsReceiptDetail(view);
}

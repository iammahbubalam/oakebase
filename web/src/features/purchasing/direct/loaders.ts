import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { directPurchasesKeys } from "./keys";
import {
  toDirectPurchaseDetail,
  toDirectPurchaseRow,
  type DirectPurchaseDetail,
  type DirectPurchaseRow,
} from "./mappers";

async function loadDirectPurchasesPage(
  organizationId: string,
  filters: { supplierId?: string; warehouseId?: string; from?: string; to?: string } | undefined,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<DirectPurchaseRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/direct-purchases", {
      params: {
        query: {
          organizationId,
          supplierId: filters?.supplierId,
          warehouseId: filters?.warehouseId,
          from: filters?.from,
          to: filters?.to,
          cursor,
          limit,
        },
      },
    }),
  );
  return { items: page.items.map(toDirectPurchaseRow), nextCursor: page.nextCursor };
}

export async function loadDirectPurchasesScreen(
  organizationId: string,
  filters?: { supplierId?: string; warehouseId?: string; from?: string; to?: string },
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, directPurchasesKeys.list(organizationId, filters), (cursor, limit) =>
      loadDirectPurchasesPage(organizationId, filters, cursor, limit),
    ),
  );
}

export async function loadDirectPurchaseDetail(id: string): Promise<DirectPurchaseDetail> {
  const view = await unwrap(
    serverApi.GET("/api/v1/direct-purchases/{id}", {
      params: { path: { id } },
    }),
  );
  return toDirectPurchaseDetail(view);
}

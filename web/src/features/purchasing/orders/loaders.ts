import { baseUnitCodesOf } from "@/domain/units";
import "server-only";
import type { WithBaseUnits } from "@/domain/units";
import type { DehydratedState } from "@tanstack/react-query";
import { ApiError } from "@/data/api/errors";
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
  filters: { status?: POStatus; q?: string; supplierId?: string },
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<PurchaseOrderRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/purchase-orders", {
      params: {
        query: {
          organizationId,
          status: filters.status,
          q: filters.q,
          supplierId: filters.supplierId,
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
  filters: { status?: POStatus; q?: string; supplierId?: string } = {},
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, purchasingKeys.list(organizationId, filters), (cursor, limit) =>
      loadPurchaseOrdersPage(organizationId, filters, cursor, limit),
    ),
  );
}

/** One order; another organization's order is "not found" here (rule F5). */
export async function loadPurchaseOrderDetail(
  organizationId: string,
  id: string,
): Promise<WithBaseUnits<PurchaseOrderDetail>> {
  const view = await unwrap(
    serverApi.GET("/api/v1/purchase-orders/{id}", {
      params: { path: { id } },
    }),
  );
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, {
      code: "PURCHASING.PURCHASE_ORDER_NOT_FOUND",
      message: "Purchase order not found",
    });
  }
  const baseUnits = baseUnitCodesOf(view.lines);
  return { ...toPurchaseOrderDetail(view), baseUnits };
}

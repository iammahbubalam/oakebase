import "server-only";
import { loadBaseUnitCodes, loadProductOptions, loadUnitOptions } from "@/features/catalog/server";
import type { WithBaseUnits } from "@/domain/units";
import { loadBranches } from "@/features/organization/server";
import { loadSupplierOptions } from "@/features/supplier/server";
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
  const baseUnits = await loadBaseUnitCodes(view.lines.map((line) => line.productId));
  return { ...toPurchaseOrderDetail(view), baseUnits };
}

/** What the new-order form offers: every branch, active supplier and active product, read whole. */
export async function loadPurchaseOrderReferences(organizationId: string) {
  const [branches, suppliers, products, units] = await Promise.all([
    loadBranches(organizationId),
    loadSupplierOptions(organizationId),
    loadProductOptions(organizationId),
    loadUnitOptions(),
  ]);
  return { branches, suppliers, products, units };
}

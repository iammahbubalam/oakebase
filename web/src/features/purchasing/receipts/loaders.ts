import { baseUnitCodesOf } from "@/domain/units";
import "server-only";
import { invoiceStatusQuery, type InvoiceStatusFilter } from "@/domain/invoice-status";
import { allPages } from "@/data/api/all-pages";
import { ApiError } from "@/data/api/errors";
import { loadBatchTrackedIds } from "@/features/catalog/server";
import { toPurchaseOrderDetail, toPurchaseOrderRow, type PurchaseOrderRow } from "../orders/mappers";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { receiptsKeys } from "./keys";
import {
  reversalLinkOf,
  toReceivableLines,
  toGoodsReceiptDetail,
  toGoodsReceiptRow,
  type GoodsReceiptRow,
} from "./mappers";

async function loadGoodsReceiptsPage(
  organizationId: string,
  filters:
    | {
        locationId?: string;
        orgUnitId?: string;
        supplierId?: string;
        purchaseOrderId?: string;
        q?: string;
        from?: string;
        to?: string;
        invoiceStatus?: InvoiceStatusFilter;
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
          q: filters?.q,
          locationId: filters?.locationId,
          orgUnitId: filters?.orgUnitId,
          supplierId: filters?.supplierId,
          purchaseOrderId: filters?.purchaseOrderId,
          from: filters?.from,
          to: filters?.to,
          invoiceStatus: invoiceStatusQuery(filters?.invoiceStatus),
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
    locationId?: string;
    orgUnitId?: string;
    supplierId?: string;
    purchaseOrderId?: string;
    from?: string;
    to?: string;
    invoiceStatus?: InvoiceStatusFilter;
  },
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, receiptsKeys.list(organizationId, filters), (cursor, limit) =>
      loadGoodsReceiptsPage(organizationId, filters, cursor, limit),
    ),
  );
}

/** One document; another organization's reads as not found here (rule F5). */
export async function loadGoodsReceiptDetail(organizationId: string, id: string) {
  const view = await unwrap(
    serverApi.GET("/api/v1/goods-receipts/{id}", {
      params: { path: { id } },
    }),
  );
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, { code: "PURCHASING.GRN_NOT_FOUND", message: "Goods receipt not found" });
  }
  const siblings = await allPages((cursor) =>
    serverApi.GET("/api/v1/goods-receipts", {
      params: { query: { organizationId, purchaseOrderId: view.purchaseOrderId, cursor, limit: 200 } },
    }),
  );
  const baseUnits = baseUnitCodesOf(view.lines);
  return { receipt: toGoodsReceiptDetail(view), reversal: reversalLinkOf(view, siblings), baseUnits };
}

/** The orders goods can still be received against: APPROVED and PARTIALLY_RECEIVED, oldest first. */
export async function loadReceivableOrders(organizationId: string): Promise<PurchaseOrderRow[]> {
  const [approved, partial] = await Promise.all(
    (["APPROVED", "PARTIALLY_RECEIVED"] as const).map((status) =>
      allPages((cursor) =>
        serverApi.GET("/api/v1/purchase-orders", {
          params: { query: { organizationId, status, cursor, limit: 200 } },
        }),
      ),
    ),
  );
  return [...(approved ?? []), ...(partial ?? [])]
    .sort((a, b) => a.occurredAt.localeCompare(b.occurredAt))
    .map(toPurchaseOrderRow);
}

/**
 * Everything the receive form needs for one order: the order (another organization's reads as not found),
 * its open lines with batch-tracking known, (the places come from `loadPlaceChoices`).
 */
export async function loadReceiveContext(organizationId: string, purchaseOrderId: string) {
  const view = await unwrap(
    serverApi.GET("/api/v1/purchase-orders/{id}", { params: { path: { id: purchaseOrderId } } }),
  );
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, {
      code: "PURCHASING.PURCHASE_ORDER_NOT_FOUND",
      message: "Purchase order not found",
    });
  }
  const productIds = view.lines.map((line) => line.productId);
  const tracked = await loadBatchTrackedIds(productIds);
  const baseUnits = new Map(
    view.lines.map((line) => [line.productId, { uomId: line.baseUomId, code: line.baseUomCode }]),
  );
  return {
    order: toPurchaseOrderDetail(view),
    lines: toReceivableLines(
      view,
      (productId) => tracked.has(productId),
      (productId) => {
        const unit = baseUnits.get(productId);
        return unit && { uomId: unit.uomId, code: unit.code };
      },
    ),
  };
}

import "server-only";
import { invoiceStatusQuery, type InvoiceStatusFilter } from "@/domain/invoice-status";
import { allPages } from "@/data/api/all-pages";
import { ApiError } from "@/data/api/errors";
import { loadBaseUnitCodes, loadBaseUnitsOf, loadProductOptions } from "@/features/catalog/server";
import { loadWarehouses } from "@/features/organization/server";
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
        branchId?: string;
        warehouseId?: string;
        supplierId?: string;
        purchaseOrderId?: string;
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
          branchId: filters?.branchId,
          warehouseId: filters?.warehouseId,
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
    branchId?: string;
    warehouseId?: string;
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
  const baseUnits = await loadBaseUnitCodes(view.lines.map((line) => line.productId));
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
 * its open lines with batch-tracking known, and the warehouses (the page keeps those the user may receive at).
 */
export async function loadReceiveContext(organizationId: string, purchaseOrderId: string) {
  const [view, products, warehouses] = await Promise.all([
    unwrap(serverApi.GET("/api/v1/purchase-orders/{id}", { params: { path: { id: purchaseOrderId } } })),
    loadProductOptions(organizationId),
    loadWarehouses(organizationId),
  ]);
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, {
      code: "PURCHASING.PURCHASE_ORDER_NOT_FOUND",
      message: "Purchase order not found",
    });
  }
  const baseUnits = await loadBaseUnitsOf(view.lines.map((line) => line.productId));
  const tracked = new Set(products.filter((p) => p.batchTracked).map((p) => p.id));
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
    warehouses: warehouses.map((w) => ({ id: w.id, code: w.code, name: w.name })),
  };
}

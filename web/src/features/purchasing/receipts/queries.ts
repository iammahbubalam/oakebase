import { invoiceStatusQuery, type InvoiceStatusFilter } from "@/domain/invoice-status";
import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toGoodsReceiptRow, type GoodsReceiptRow } from "./mappers";

export function fetchGoodsReceiptsPage(
  organizationId: string,
  filters?: {
    locationId?: string;
    orgUnitId?: string;
    supplierId?: string;
    purchaseOrderId?: string;
    q?: string;
    from?: string;
    to?: string;
    invoiceStatus?: InvoiceStatusFilter;
  },
): FetchPage<GoodsReceiptRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/goods-receipts", {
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
    return {
      items: page.items.map(toGoodsReceiptRow),
      nextCursor: page.nextCursor,
    };
  };
}

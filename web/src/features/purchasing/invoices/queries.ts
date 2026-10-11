import { paymentStatusQuery, type PaymentStatusFilter } from "@/domain/payment-status";
import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toSupplierInvoiceRow, type SupplierInvoiceRow } from "./mappers";

export function fetchSupplierInvoicesPage(
  organizationId: string,
  filters?: {
    supplierId?: string;
    branchId?: string;
    from?: string;
    to?: string;
    paymentStatus?: PaymentStatusFilter;
  },
): FetchPage<SupplierInvoiceRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/supplier-invoices", {
        params: {
          query: {
            organizationId,
            supplierId: filters?.supplierId,
            branchId: filters?.branchId,
            from: filters?.from,
            to: filters?.to,
            paymentStatus: paymentStatusQuery(filters?.paymentStatus),
            cursor,
            limit,
          },
        },
      }),
    );
    return {
      items: page.items.map(toSupplierInvoiceRow),
      nextCursor: page.nextCursor,
    };
  };
}

import { paymentStatusQuery } from "@/domain/payment-status";
import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toSalesInvoiceRow, type SalesInvoiceRow } from "./mappers";
import type { SalesInvoiceFilters } from "./schemas";

export function fetchSalesInvoicesPage(
  organizationId: string,
  filters?: SalesInvoiceFilters,
): FetchPage<SalesInvoiceRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/sales-invoices", {
        params: {
          query: {
            organizationId,
            q: filters?.q,
            ...filters,
            paymentStatus: paymentStatusQuery(filters?.paymentStatus),
            cursor,
            limit,
          },
        },
      }),
    );
    return { items: page.items.map(toSalesInvoiceRow), nextCursor: page.nextCursor };
  };
}

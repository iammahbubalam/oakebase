import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toSupplierPaymentRow, type SupplierPaymentRow } from "./mappers";

export function fetchSupplierPaymentsPage(
  organizationId: string,
  filters?: { q?: string; supplierId?: string; from?: string; to?: string },
): FetchPage<SupplierPaymentRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/supplier-payments", {
        params: {
          query: {
            organizationId,
            q: filters?.q,
            supplierId: filters?.supplierId,
            from: filters?.from,
            to: filters?.to,
            cursor,
            limit,
          },
        },
      }),
    );
    return {
      items: page.items.map(toSupplierPaymentRow),
      nextCursor: page.nextCursor,
    };
  };
}

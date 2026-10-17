import { paymentStatusQuery, type PaymentStatusFilter } from "@/domain/payment-status";
import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toDirectPurchaseRow, type DirectPurchaseRow } from "./mappers";

export function fetchDirectPurchasesPage(
  organizationId: string,
  filters?: {
    supplierId?: string;
    locationId?: string;
    orgUnitId?: string;
    q?: string;
    from?: string;
    to?: string;
    paymentStatus?: PaymentStatusFilter;
  },
): FetchPage<DirectPurchaseRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/direct-purchases", {
        params: {
          query: {
            organizationId,
            q: filters?.q,
            supplierId: filters?.supplierId,
            locationId: filters?.locationId,
            orgUnitId: filters?.orgUnitId,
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
      items: page.items.map(toDirectPurchaseRow),
      nextCursor: page.nextCursor,
    };
  };
}

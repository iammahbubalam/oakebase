import { invoiceStatusQuery } from "@/domain/invoice-status";
import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toDeliveryRow, type DeliveryRow } from "./mappers";
import type { DeliveryFilters } from "./schemas";

export function fetchDeliveriesPage(
  organizationId: string,
  filters?: DeliveryFilters,
): FetchPage<DeliveryRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/deliveries", {
        params: {
          query: {
            organizationId,
            q: filters?.q,
            ...filters,
            invoiceStatus: invoiceStatusQuery(filters?.invoiceStatus),
            cursor,
            limit,
          },
        },
      }),
    );
    return { items: page.items.map(toDeliveryRow), nextCursor: page.nextCursor };
  };
}

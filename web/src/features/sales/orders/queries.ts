import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toSalesOrderRow, type SalesOrderRow } from "./mappers";
import type { SalesOrderFilters } from "./schemas";

export function fetchSalesOrdersPage(
  organizationId: string,
  filters?: SalesOrderFilters,
): FetchPage<SalesOrderRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/sales-orders", {
        params: {
          query: {
            organizationId,
            warehouseId: filters?.warehouseId,
            customerId: filters?.customerId,
            status: filters?.status,
            from: filters?.from,
            to: filters?.to,
            cursor,
            limit,
          },
        },
      }),
    );
    return {
      items: page.items.map(toSalesOrderRow),
      nextCursor: page.nextCursor,
    };
  };
}

import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toStockBalanceRow, type StockBalanceRow } from "./mappers";
import type { StockFilters } from "./schemas";

export function fetchStockBalancesPage(
  organizationId: string,
  warehouseId: string,
  filters: StockFilters,
): FetchPage<StockBalanceRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/inventory/balances", {
        params: {
          query: {
            organizationId,
            warehouseId,
            productId: filters.productId,
            batchId: filters.batchId,
            includeEmpty: filters.includeEmpty,
            cursor,
            limit,
          },
        },
      }),
    );
    return {
      items: page.items.map(toStockBalanceRow),
      nextCursor: page.nextCursor,
    };
  };
}

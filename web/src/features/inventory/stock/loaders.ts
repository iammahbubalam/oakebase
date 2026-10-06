import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { stocksKeys } from "./keys";
import { toStockBalanceRow, type StockBalanceRow } from "./mappers";
import type { StockFilters } from "./schemas";

async function loadStockBalancesPage(
  organizationId: string,
  warehouseId: string,
  filters: StockFilters,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<StockBalanceRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/inventory/balances", {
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
  return { items: page.items.map(toStockBalanceRow), nextCursor: page.nextCursor };
}

export async function loadStockBalancesScreen(
  organizationId: string,
  warehouseId: string,
  filters: StockFilters,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(
      client,
      stocksKeys.list(organizationId, warehouseId, filters as Record<string, string | boolean>),
      (cursor, limit) => loadStockBalancesPage(organizationId, warehouseId, filters, cursor, limit),
    ),
  );
}

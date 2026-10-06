"use client";

import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { useCursorList } from "@/data/query/cursor-list";
import { stocksKeys } from "../keys";
import { fetchStockBalancesPage } from "../queries";
import type { StockFilters } from "../schemas";

export interface StockBalancesListProps {
  organizationId: string;
  warehouseId: string;
  filters: StockFilters;
}

export function StockBalancesList({ organizationId, warehouseId, filters }: StockBalancesListProps) {
  const list = useCursorList(
    stocksKeys.list(organizationId, warehouseId, filters as Record<string, string | boolean>),
    fetchStockBalancesPage(organizationId, warehouseId, filters),
  );

  return (
    <div className="space-y-4">
      {/* TODO: Add filter controls and table layout */}
      <ul className="divide-y text-sm">
        {list.rows.map((row) => (
          <li key={`${row.warehouseId}-${row.productId}-${row.batchId || "no-batch"}`} className="py-3">
            {row.productCode} - {row.productName}: {row.quantityOnHand}
          </li>
        ))}
      </ul>
      <LoadMoreFooter
        noun="balances"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

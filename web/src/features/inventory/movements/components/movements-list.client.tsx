"use client"; // movements list subscribes to cursor pagination

import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { useCursorList } from "@/data/query/cursor-list";
import { movementsKeys } from "../keys";
import { fetchMovementsPage } from "../queries";
import type { MovementFilters } from "../schemas";
import { MovementFiltersForm } from "./movement-filters.client";

export interface MovementsListProps {
  organizationId: string;
  warehouseId: string;
  filters: MovementFilters;
}

export function MovementsList({ organizationId, warehouseId, filters }: MovementsListProps) {
  const list = useCursorList(
    movementsKeys.list(organizationId, warehouseId, filters as Record<string, string>),
    fetchMovementsPage(organizationId, warehouseId, filters),
  );

  return (
    <div className="space-y-4">
      <MovementFiltersForm warehouseId={warehouseId} />
      {/* TODO: Add table layout here */}
      <ul className="divide-y text-sm">
        {list.rows.map((row) => (
          <li key={row.id} className="py-3">
            {row.productCode} - {row.productName} ({row.movementType}): {row.quantity}
          </li>
        ))}
      </ul>
      <LoadMoreFooter
        noun="movements"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

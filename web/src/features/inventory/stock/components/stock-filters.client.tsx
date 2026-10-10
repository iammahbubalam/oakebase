"use client";

import { useUpdateSearchParams } from "@/lib/url/use-update-search-params";
import { Select } from "@/components/ui/select";
import type { StockFilters } from "../schemas";

export interface StockFiltersFormProps {
  warehouses: { id: string; code: string; name: string }[];
  currentWarehouseId: string;
  filters: StockFilters;
}

export function StockFiltersForm({ warehouses, currentWarehouseId, filters }: StockFiltersFormProps) {
  const update = useUpdateSearchParams();

  return (
    <div className="flex flex-wrap items-center justify-between gap-4 rounded-lg border bg-card p-4">
      <div className="flex flex-wrap items-center gap-3">
        <label htmlFor="stock-warehouse-select" className="text-sm font-medium text-foreground">
          Warehouse:
        </label>
        <Select
          id="stock-warehouse-select"
          className="w-56"
          value={currentWarehouseId}
          onChange={(e) => update({ warehouseId: e.target.value })}
        >
          {warehouses.map((w) => (
            <option key={w.id} value={w.id}>
              {w.name} ({w.code})
            </option>
          ))}
        </Select>
      </div>

      <label className="flex cursor-pointer items-center gap-2 text-sm text-muted-foreground">
        <input
          type="checkbox"
          checked={Boolean(filters.includeEmpty)}
          onChange={(e) => update({ includeEmpty: e.target.checked ? "true" : undefined })}
          className="size-4 rounded border-input accent-primary"
        />
        Show zero balances
      </label>
    </div>
  );
}

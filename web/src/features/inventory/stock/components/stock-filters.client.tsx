"use client";

import { useUpdateSearchParams } from "@/lib/url/use-update-search-params";
import { Select } from "@/components/ui/select";
import type { StockLocation } from "../../locations/mappers";
import { LocationOptions } from "@/components/patterns/location-options";
import type { StockFilters } from "../schemas";

export interface StockFiltersFormProps {
  locations: StockLocation[];
  currentLocationId: string;
  filters: StockFilters;
}

export function StockFiltersForm({ locations, currentLocationId, filters }: StockFiltersFormProps) {
  const update = useUpdateSearchParams();

  return (
    <div className="flex flex-wrap items-center justify-between gap-4 rounded-lg border bg-card p-4">
      <div className="flex flex-wrap items-center gap-3">
        <label htmlFor="stock-place-select" className="text-sm font-medium text-foreground">
          Place:
        </label>
        <Select
          id="stock-place-select"
          className="w-56"
          value={currentLocationId}
          onChange={(e) => update({ locationId: e.target.value })}
        >
          <LocationOptions choices={locations} />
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

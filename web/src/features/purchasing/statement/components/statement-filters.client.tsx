"use client";

import { DateRangeFilter } from "@/components/patterns/date-range-filter.client";
import type { StatementFilters } from "../schemas";

/** The statement's date range. `urlFilters` are the dates the URL holds, not the request's instants. */
export function StatementFiltersForm({ urlFilters }: { urlFilters: StatementFilters }) {
  return (
    <div className="grid grid-cols-1 gap-4 sm:grid-cols-3 rounded-lg border bg-card p-4">
      <DateRangeFilter from={urlFilters.from} to={urlFilters.to} />
    </div>
  );
}

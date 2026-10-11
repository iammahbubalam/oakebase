import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import Link from "next/link";
import { ErrorState } from "@/components/patterns/error-state.client";
import type { PickerOption } from "@/components/patterns/option-picker.client";
import { PageHeader } from "@/components/patterns/page-header";
import { orgPath } from "@/lib/url/org-path";
import { MovementFiltersForm } from "./movement-filters.client";
import { MovementsList } from "./movements-list.client";
import type { MovementFilters } from "../schemas";

export interface StockMovementsProps {
  organizationId: string;
  orgSlug: string;
  warehouseId: string;
  warehouses: { id: string; code: string; name: string }[];
  /** What the request uses (dates already turned into instants). */
  filters: MovementFilters;
  /** What the URL says (dates as typed) — the filter bar shows these. */
  urlFilters: MovementFilters;
  productOptions: readonly PickerOption[];
  timeZone: string | null;
  /** The first page — or why there is none. The filter bar stays either way, so a filter can be undone. */
  result: { state: DehydratedState; error?: undefined } | { error: unknown; state?: undefined };
}

export function StockMovements({
  organizationId,
  orgSlug,
  warehouseId,
  warehouses,
  filters,
  urlFilters,
  productOptions,
  timeZone,
  result,
}: StockMovementsProps) {
  return (
    <div className="space-y-6">
      <nav aria-label="Breadcrumb" className="text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/inventory")} className="hover:underline">
          Inventory
        </Link>
        <span aria-hidden> / </span>Movement ledger
      </nav>

      <PageHeader
        title="Movement ledger"
        description="Immutable record of every receipt, issue, transfer and adjustment."
      />

      <MovementFiltersForm
        warehouses={warehouses}
        currentWarehouseId={warehouseId}
        urlFilters={urlFilters}
        productOptions={productOptions}
      />

      {result.state ? (
        <HydrationBoundary state={result.state}>
          <MovementsList
            organizationId={organizationId}
            orgSlug={orgSlug}
            warehouseId={warehouseId}
            filters={filters}
            timeZone={timeZone}
          />
        </HydrationBoundary>
      ) : (
        <ErrorState error={result.error} />
      )}
    </div>
  );
}

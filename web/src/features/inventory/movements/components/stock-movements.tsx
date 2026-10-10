import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import Link from "next/link";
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
  filters: MovementFilters;
  timeZone: string | null;
  state: DehydratedState;
}

export function StockMovements({
  organizationId,
  orgSlug,
  warehouseId,
  warehouses,
  filters,
  timeZone,
  state,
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

      <MovementFiltersForm warehouses={warehouses} currentWarehouseId={warehouseId} />

      <HydrationBoundary state={state}>
        <MovementsList
          organizationId={organizationId}
          warehouseId={warehouseId}
          filters={filters}
          timeZone={timeZone}
        />
      </HydrationBoundary>
    </div>
  );
}

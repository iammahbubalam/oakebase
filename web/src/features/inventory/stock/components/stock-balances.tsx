import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { orgPath } from "@/lib/url/org-path";
import { StockBalancesList } from "./stock-balances-list.client";
import { StockFiltersForm } from "./stock-filters.client";
import type { StockFilters } from "../schemas";

export interface StockBalancesProps {
  organizationId: string;
  orgSlug: string;
  warehouseId: string;
  warehouses: { id: string; code: string; name: string }[];
  filters: StockFilters;
  currency: string | null;
  state: DehydratedState;
}

export function StockBalances({
  organizationId,
  orgSlug,
  warehouseId,
  warehouses,
  filters,
  currency,
  state,
}: StockBalancesProps) {
  return (
    <div className="space-y-6">
      <nav aria-label="Breadcrumb" className="text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/inventory")} className="hover:underline">
          Inventory
        </Link>
        <span aria-hidden> / </span>Stock on hand
      </nav>

      <PageHeader
        title="Stock on hand"
        description="Quantities on hand, reservations, and valuation per warehouse."
      />

      <StockFiltersForm warehouses={warehouses} currentWarehouseId={warehouseId} filters={filters} />

      <HydrationBoundary state={state}>
        <StockBalancesList
          organizationId={organizationId}
          warehouseId={warehouseId}
          filters={filters}
          currency={currency}
        />
      </HydrationBoundary>
    </div>
  );
}

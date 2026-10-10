import type { Metadata } from "next";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { loadWarehouses } from "@/features/organization/server";
import { StockBalances, stockFiltersSchema } from "@/features/inventory";
import { canReadStock, loadStockBalancesScreen } from "@/features/inventory/server";

export const metadata: Metadata = { title: "Stock on hand" };

export default async function StockRoute({ params, searchParams }: PageProps<"/[org]/inventory/stock">) {
  const { org } = await params;
  const rawFilters = await searchParams;
  const filters = stockFiltersSchema.parse(rawFilters);

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadStock(session, organization.id)) {
    return <NoPermission what="viewing stock on hand" />;
  }

  const warehouses = await loadWarehouses(organization.id);
  if (warehouses.length === 0) {
    return (
      <EmptyState title="No warehouses found">
        Create at least one warehouse before viewing stock balances.
      </EmptyState>
    );
  }

  const activeWarehouseId =
    filters.warehouseId && warehouses.some((w) => w.id === filters.warehouseId)
      ? filters.warehouseId
      : warehouses[0]!.id;

  const state = await attempt(() =>
    loadStockBalancesScreen(organization.id, activeWarehouseId, {
      ...filters,
      warehouseId: activeWarehouseId,
    }),
  );
  if (!state.ok) return <ErrorState error={state.error} />;

  return (
    <StockBalances
      organizationId={organization.id}
      orgSlug={organization.slug}
      warehouseId={activeWarehouseId}
      warehouses={warehouses.map((w) => ({ id: w.id, code: w.code, name: w.name }))}
      filters={filters}
      currency={organization.baseCurrency}
      state={state.data}
    />
  );
}

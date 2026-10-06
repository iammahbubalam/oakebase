import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { StockBalances } from "@/features/inventory";
import { canReadStock, loadStockBalancesScreen } from "@/features/inventory/server";
import { stockFiltersSchema } from "@/features/inventory";

export const metadata: Metadata = { title: "Stock on Hand" };

export default async function StockRoute({
  params,
  searchParams,
}: PageProps<"/[org]/inventory/stock">) {
  const { org } = await params;
  const rawFilters = await searchParams;
  const filters = stockFiltersSchema.parse(rawFilters);

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadStock(session, organization.id)) {
    return <NoPermission what="viewing stock on hand" />;
  }

  // TODO: Default to first warehouse if warehouseId not provided
  const warehouseId = typeof filters.warehouseId === "string" ? filters.warehouseId : "";

  const state = await attempt(() =>
    loadStockBalancesScreen(organization.id, warehouseId, filters),
  );
  if (!state.ok) return <ErrorState error={state.error} />;

  return (
    <StockBalances
      organizationId={organization.id}
      warehouseId={warehouseId}
      filters={filters}
      state={state.data}
    />
  );
}

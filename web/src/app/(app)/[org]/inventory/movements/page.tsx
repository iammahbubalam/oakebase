import type { Metadata } from "next";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { loadWarehouses } from "@/features/organization/server";
import { StockMovements, movementFiltersSchema } from "@/features/inventory";
import { canReadMovements, loadMovementsScreen } from "@/features/inventory/server";

export const metadata: Metadata = { title: "Movement ledger" };

export default async function MovementsRoute({
  params,
  searchParams,
}: PageProps<"/[org]/inventory/movements">) {
  const { org } = await params;
  const rawFilters = await searchParams;
  const filters = movementFiltersSchema.parse(rawFilters);

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadMovements(session, organization.id)) {
    return <NoPermission what="viewing movement ledger" />;
  }

  const warehouses = await loadWarehouses(organization.id);
  if (warehouses.length === 0) {
    return (
      <EmptyState title="No warehouses found">
        Create at least one warehouse before viewing movements.
      </EmptyState>
    );
  }

  const activeWarehouseId =
    filters.warehouseId && warehouses.some((w) => w.id === filters.warehouseId)
      ? filters.warehouseId
      : warehouses[0]!.id;

  const state = await attempt(() =>
    loadMovementsScreen(organization.id, activeWarehouseId, { ...filters, warehouseId: activeWarehouseId }),
  );
  if (!state.ok) {
    if (state.error.message === "IDENTITY.NO_PERMISSION") {
      return <NoPermission what="viewing movement ledger" />;
    }
    return <ErrorState error={state.error} />;
  }

  return (
    <StockMovements
      organizationId={organization.id}
      orgSlug={organization.slug}
      warehouseId={activeWarehouseId}
      warehouses={warehouses.map((w) => ({ id: w.id, code: w.code, name: w.name }))}
      filters={filters}
      timeZone={organization.timezone}
      state={state.data}
    />
  );
}

import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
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

  // TODO: Default to first warehouse if warehouseId not provided
  const warehouseId = typeof filters.warehouseId === "string" ? filters.warehouseId : "";

  const state = await attempt(() =>
    loadMovementsScreen(organization.id, warehouseId, filters),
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
      warehouseId={warehouseId}
      filters={filters}
      state={state.data}
    />
  );
}

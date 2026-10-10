import type { Metadata } from "next";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { StockBalances } from "@/features/inventory";
import {
  STOCK_FILTERS,
  canReadInventory,
  canReadInventoryAt,
  loadStockBalancesScreen,
  toStockFilters,
} from "@/features/inventory/server";
import { loadWarehouses } from "@/features/organization/server";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Stock on hand" };

export default async function StockRoute({ params, searchParams }: PageProps<"/[org]/inventory/stock">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadInventory(session, organization.id)) {
    return <NoPermission what="viewing stock on hand" />;
  }

  const filters = toStockFilters(parseSearchParams(STOCK_FILTERS, raw));
  const warehouses = await attempt(() => loadWarehouses(organization.id));
  if (!warehouses.ok) {
    return (
      <>
        <PageHeader title="Stock on hand" />
        <ErrorState error={warehouses.error} />
      </>
    );
  }
  const readable = warehouses.data.filter((w) => canReadInventoryAt(session, organization.id, w.id));
  const active = readable.find((w) => w.id === filters.warehouseId) ?? readable[0];
  if (!active) {
    return (
      <EmptyState title="No warehouses found">
        Create at least one warehouse before viewing stock balances.
      </EmptyState>
    );
  }

  // The same filters feed the loader and the client list, so both use one cache key.
  const effective = { ...filters, warehouseId: active.id };
  const state = await attempt(() => loadStockBalancesScreen(organization.id, active.id, effective));
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Stock on hand" />
        <ErrorState error={state.error} />
      </>
    );
  }

  return (
    <StockBalances
      organizationId={organization.id}
      orgSlug={organization.slug}
      warehouseId={active.id}
      warehouses={readable.map((w) => ({ id: w.id, code: w.code, name: w.name }))}
      filters={effective}
      currency={organization.baseCurrency}
      state={state.data}
    />
  );
}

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
  loadReadableStockLocations,
  loadStockBalancesScreen,
  toStockFilters,
} from "@/features/inventory/server";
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
  const locations = await attempt(() => loadReadableStockLocations(session, organization.id));
  if (!locations.ok) {
    return (
      <>
        <PageHeader title="Stock on hand" />
        <ErrorState error={locations.error} />
      </>
    );
  }
  const readable = locations.data;
  const active = readable.find((w) => w.id === filters.locationId) ?? readable[0];
  if (!active) {
    return (
      <EmptyState title="No locations found">
        Create at least one location before viewing stock balances.
      </EmptyState>
    );
  }

  // The same filters feed the loader and the client list, so both use one cache key.
  const effective = { ...filters, locationId: active.id };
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
      locationId={active.id}
      locations={readable}
      filters={effective}
      currency={organization.baseCurrency}
      state={state.data}
    />
  );
}

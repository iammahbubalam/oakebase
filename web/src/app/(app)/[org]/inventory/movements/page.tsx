import type { Metadata } from "next";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { StockMovements } from "@/features/inventory";
import {
  MOVEMENT_FILTERS,
  canReadInventory,
  loadReadableStockLocations,
  loadMovementsScreen,
} from "@/features/inventory/server";
import { loadProductFilterOptions } from "@/features/catalog/server";
import { loadOrgUnitOptions } from "@/features/organization/server";
import { dateRangeToInstants } from "@/lib/url/filter-fields";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Movement ledger" };

export default async function MovementsRoute({
  params,
  searchParams,
}: PageProps<"/[org]/inventory/movements">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadInventory(session, organization.id)) {
    return <NoPermission what="viewing the movement ledger" />;
  }

  const urlFilters = parseSearchParams(MOVEMENT_FILTERS, raw);
  const filters = dateRangeToInstants(urlFilters, organization.timezone);
  const [locations, productOptions, orgUnits] = await Promise.all([
    attempt(() => loadReadableStockLocations(session, organization.id)),
    attempt(() => loadProductFilterOptions(organization.id)),
    attempt(() => loadOrgUnitOptions(organization.id)), // names for the org-unit column; unreadable → no column
  ]);
  if (!locations.ok) {
    return (
      <>
        <PageHeader title="Movement ledger" />
        <ErrorState error={locations.error} />
      </>
    );
  }
  const readable = locations.data;
  const active = readable.find((w) => w.id === filters.locationId) ?? readable[0];
  if (!active) {
    return (
      <EmptyState title="No locations found">
        Create at least one location before viewing movements.
      </EmptyState>
    );
  }

  // The same filters feed the loader and the client list, so both use one cache key.
  const effective = { ...filters, locationId: active.id };
  const state = await attempt(() => loadMovementsScreen(organization.id, active.id, effective));

  return (
    <StockMovements
      organizationId={organization.id}
      orgSlug={organization.slug}
      locationId={active.id}
      locations={readable}
      filters={effective}
      timeZone={organization.timezone}
      urlFilters={urlFilters}
      productOptions={productOptions.ok ? productOptions.data : []}
      orgUnitNames={orgUnits.ok ? Object.fromEntries(orgUnits.data.map((u) => [u.id, u.name])) : {}}
      result={state.ok ? { state: state.data } : { error: state.error }}
    />
  );
}

import type { Metadata } from "next";
import { HydrationBoundary } from "@tanstack/react-query";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { FilterBar } from "@/components/patterns/filter-bar";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { PartyFilter } from "@/components/patterns/party-filter.client";
import { SelectFilter } from "@/components/patterns/select-filter.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { loadProductFilterOptions } from "@/features/catalog/server";
import { ReservationsList } from "@/features/inventory";
import {
  RESERVATION_FILTERS,
  canReadInventory,
  canReadInventoryAt,
  loadReservationsScreen,
} from "@/features/inventory/server";
import { loadWarehouses } from "@/features/organization/server";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Reservations" };

const STATUS_OPTIONS = [
  { value: "ACTIVE", label: "Active" },
  { value: "CONSUMED", label: "Delivered" },
  { value: "RELEASED", label: "Released" },
  { value: "EXPIRED", label: "Expired" },
];

export default async function ReservationsRoute({
  params,
  searchParams,
}: PageProps<"/[org]/inventory/reservations">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadInventory(session, organization.id)) {
    return <NoPermission what="viewing reservations" />;
  }

  const filters = parseSearchParams(RESERVATION_FILTERS, raw);
  const [warehouses, products] = await Promise.all([
    attempt(() => loadWarehouses(organization.id)),
    attempt(() => loadProductFilterOptions(organization.id)),
  ]);
  if (!warehouses.ok) {
    return (
      <>
        <PageHeader title="Reservations" />
        <ErrorState error={warehouses.error} />
      </>
    );
  }
  const readable = warehouses.data.filter((w) => canReadInventoryAt(session, organization.id, w.id));
  const active = readable.find((w) => w.id === filters.warehouseId) ?? readable[0];
  if (!active) {
    return (
      <EmptyState title="No warehouses found">
        Create at least one warehouse before viewing reservations.
      </EmptyState>
    );
  }

  const effective = { ...filters, warehouseId: active.id };
  const state = await attempt(() => loadReservationsScreen(organization.id, active.id, effective));
  const productOptions = products.ok ? products.data : [];

  return (
    <>
      <PageHeader
        title="Reservations"
        description="Stock set aside for confirmed sales orders. Delivering consumes it; closing or cancelling releases it."
      />
      <FilterBar>
        <SelectFilter
          label="Warehouse"
          param="warehouseId"
          value={active.id}
          required
          options={readable.map((w) => ({ value: w.id, label: `${w.name} (${w.code})` }))}
        />
        <SelectFilter label="Status" param="status" value={filters.status} options={STATUS_OPTIONS} />
        <PartyFilter label="Product" param="productId" value={filters.productId} options={productOptions} />
      </FilterBar>
      {state.ok ? (
        <HydrationBoundary state={state.data}>
          <ReservationsList
            organizationId={organization.id}
            orgSlug={organization.slug}
            warehouseId={active.id}
            filters={effective}
            timeZone={organization.timezone}
            productNames={Object.fromEntries(productOptions.map((p) => [p.id, p.label]))}
          />
        </HydrationBoundary>
      ) : (
        <ErrorState error={state.error} />
      )}
    </>
  );
}

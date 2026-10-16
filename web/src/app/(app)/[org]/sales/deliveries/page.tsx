import { TruckIcon } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { HydrationBoundary } from "@tanstack/react-query";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { buttonVariants } from "@/components/ui/button";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { DeliveriesTable } from "@/features/sales";
import {
  DELIVERY_FILTERS,
  canReadSales,
  canSellAnywhere,
  loadDeliveriesScreen,
} from "@/features/sales/server";
import { orgPath } from "@/lib/url/org-path";
import { dateRangeToInstants } from "@/lib/url/filter-fields";
import { parseSearchParams } from "@/lib/url/search-params";
import { DateRangeFilter } from "@/components/patterns/date-range-filter.client";
import { INVOICE_STATUS_OPTIONS } from "@/domain/invoice-status";
import { FilterBar } from "@/components/patterns/filter-bar";
import { PartyFilter } from "@/components/patterns/party-filter.client";
import { SelectFilter } from "@/components/patterns/select-filter.client";
import { loadCustomerFilterOptions } from "@/features/customer/server";
import { PlaceFilters } from "@/components/patterns/place-filters";
import {
  loadLocationOptions,
  loadOrgUnitOptions,
  locationFilterOptions,
  orgUnitFilterOptions,
} from "@/features/organization/server";

export const metadata: Metadata = { title: "Deliveries" };

export default async function DeliveriesRoute({
  params,
  searchParams,
}: PageProps<"/[org]/sales/deliveries">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSales(session, organization.id)) {
    return <NoPermission what="viewing deliveries" />;
  }

  const urlFilters = parseSearchParams(DELIVERY_FILTERS, raw);
  const filters = dateRangeToInstants(urlFilters, organization.timezone);
  const [state, partyOptions, placeOptions, unitOptions] = await Promise.all([
    attempt(() => loadDeliveriesScreen(organization.id, filters)),
    attempt(() => loadCustomerFilterOptions(organization.id)),
    attempt(() => loadLocationOptions(organization.id)),
    attempt(() => loadOrgUnitOptions(organization.id)),
  ]);

  return (
    <>
      <PageHeader
        title="Deliveries"
        description="Goods that left a place against a sales order."
        actions={
          canSellAnywhere(session, organization.id) ? (
            <Link
              href={orgPath(organization.slug, "/sales/deliveries/new")}
              className={buttonVariants({ size: "sm" })}
            >
              <TruckIcon data-icon="inline-start" />
              Deliver goods
            </Link>
          ) : null
        }
      />
      <FilterBar>
        <PartyFilter
          label="Customer"
          param="customerId"
          value={urlFilters.customerId}
          options={partyOptions.ok ? partyOptions.data : []}
        />
        <PlaceFilters
          places={placeOptions.ok ? locationFilterOptions(placeOptions.data) : []}
          orgUnits={unitOptions.ok ? orgUnitFilterOptions(unitOptions.data) : []}
          locationId={urlFilters.locationId}
          orgUnitId={urlFilters.orgUnitId}
        />
        <SelectFilter
          label="Invoicing"
          param="invoiceStatus"
          value={urlFilters.invoiceStatus}
          options={INVOICE_STATUS_OPTIONS}
        />
        <DateRangeFilter from={urlFilters.from} to={urlFilters.to} />
      </FilterBar>
      {state.ok ? (
        <HydrationBoundary state={state.data}>
          <DeliveriesTable
            organizationId={organization.id}
            orgSlug={organization.slug}
            timeZone={organization.timezone}
            filters={filters}
          />
        </HydrationBoundary>
      ) : (
        <ErrorState error={state.error} />
      )}
    </>
  );
}

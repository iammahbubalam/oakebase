import { BanknoteIcon } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { HydrationBoundary } from "@tanstack/react-query";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { buttonVariants } from "@/components/ui/button";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { CustomerReceiptsTable } from "@/features/sales";
import {
  CUSTOMER_RECEIPT_FILTERS,
  canReadSalesFinance,
  canReceiveMoneyAnywhere,
  loadCustomerReceiptsScreen,
} from "@/features/sales/server";
import { orgPath } from "@/lib/url/org-path";
import { dateRangeToInstants } from "@/lib/url/filter-fields";
import { parseSearchParams } from "@/lib/url/search-params";
import { DateRangeFilter } from "@/components/patterns/date-range-filter.client";
import { FilterBar } from "@/components/patterns/filter-bar";
import { PartyFilter } from "@/components/patterns/party-filter.client";
import { loadCustomerFilterOptions } from "@/features/customer/server";
import { PlaceFilters } from "@/components/patterns/place-filters";
import {
  loadLocationOptions,
  loadOrgUnitOptions,
  locationFilterOptions,
  orgUnitFilterOptions,
} from "@/features/organization/server";

export const metadata: Metadata = { title: "Customer receipts" };

export default async function CustomerreceiptsRoute({
  params,
  searchParams,
}: PageProps<"/[org]/sales/receipts">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSalesFinance(session, organization.id)) {
    return <NoPermission what="viewing customer receipts" />;
  }

  const urlFilters = parseSearchParams(CUSTOMER_RECEIPT_FILTERS, raw);
  const filters = dateRangeToInstants(urlFilters, organization.timezone);
  const [state, partyOptions, placeOptions, unitOptions] = await Promise.all([
    attempt(() => loadCustomerReceiptsScreen(organization.id, filters)),
    attempt(() => loadCustomerFilterOptions(organization.id)),
    attempt(() => loadLocationOptions(organization.id)),
    attempt(() => loadOrgUnitOptions(organization.id)),
  ]);

  return (
    <>
      <PageHeader
        title="Customer receipts"
        description="Money received from customers."
        actions={
          canReceiveMoneyAnywhere(session, organization.id) ? (
            <Link
              href={orgPath(organization.slug, "/sales/receipts/new")}
              className={buttonVariants({ size: "sm" })}
            >
              <BanknoteIcon data-icon="inline-start" />
              Record receipt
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
        <DateRangeFilter from={urlFilters.from} to={urlFilters.to} />
      </FilterBar>
      {state.ok ? (
        <HydrationBoundary state={state.data}>
          <CustomerReceiptsTable
            organizationId={organization.id}
            orgSlug={organization.slug}
            currency={organization.baseCurrency}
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

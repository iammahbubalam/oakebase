import { ShoppingBasketIcon } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { HydrationBoundary } from "@tanstack/react-query";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { buttonVariants } from "@/components/ui/button";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { DirectPurchasesTable } from "@/features/purchasing";
import {
  DIRECT_PURCHASE_FILTERS,
  canDirectPurchase,
  canReadPurchasing,
  loadDirectPurchasesScreen,
} from "@/features/purchasing/server";
import { dateRangeToInstants } from "@/lib/url/filter-fields";
import { orgPath } from "@/lib/url/org-path";
import { parseSearchParams } from "@/lib/url/search-params";
import { DateRangeFilter } from "@/components/patterns/date-range-filter.client";
import { PAYMENT_STATUS_OPTIONS } from "@/domain/payment-status";
import { FilterBar } from "@/components/patterns/filter-bar";
import { PartyFilter } from "@/components/patterns/party-filter.client";
import { SelectFilter } from "@/components/patterns/select-filter.client";
import { loadSupplierFilterOptions } from "@/features/supplier/server";
import { PlaceFilters } from "@/components/patterns/place-filters";
import {
  loadLocationOptions,
  loadOrgUnitOptions,
  locationFilterOptions,
  orgUnitFilterOptions,
} from "@/features/organization/server";

export const metadata: Metadata = { title: "Direct Purchases" };

export default async function DirectPurchasesRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/direct">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="viewing direct purchases" />;
  }

  const urlFilters = parseSearchParams(DIRECT_PURCHASE_FILTERS, raw);
  const filters = dateRangeToInstants(urlFilters, organization.timezone);
  const [state, partyOptions, placeOptions, unitOptions] = await Promise.all([
    attempt(() => loadDirectPurchasesScreen(organization.id, filters)),
    attempt(() => loadSupplierFilterOptions(organization.id)),
    attempt(() => loadLocationOptions(organization.id)),
    attempt(() => loadOrgUnitOptions(organization.id)),
  ]);

  return (
    <>
      <PageHeader
        title="Direct purchases"
        description="Goods bought on the spot, without a purchase order."
        actions={
          canDirectPurchase(session, organization.id) ? (
            <Link
              href={orgPath(organization.slug, "/purchasing/direct/new")}
              className={buttonVariants({ size: "sm" })}
            >
              <ShoppingBasketIcon data-icon="inline-start" />
              Record direct purchase
            </Link>
          ) : null
        }
      />
      <FilterBar>
        <PartyFilter
          label="Supplier"
          param="supplierId"
          value={urlFilters.supplierId}
          options={partyOptions.ok ? partyOptions.data : []}
        />
        <PlaceFilters
          places={placeOptions.ok ? locationFilterOptions(placeOptions.data) : []}
          orgUnits={unitOptions.ok ? orgUnitFilterOptions(unitOptions.data) : []}
          locationId={urlFilters.locationId}
          orgUnitId={urlFilters.orgUnitId}
        />
        <SelectFilter
          label="Payment"
          param="paymentStatus"
          value={urlFilters.paymentStatus}
          options={PAYMENT_STATUS_OPTIONS}
        />
        <DateRangeFilter from={urlFilters.from} to={urlFilters.to} />
      </FilterBar>
      {state.ok ? (
        <HydrationBoundary state={state.data}>
          <DirectPurchasesTable
            currency={organization.baseCurrency}
            timeZone={organization.timezone}
            organizationId={organization.id}
            orgSlug={organization.slug}
            filters={filters}
          />
        </HydrationBoundary>
      ) : (
        <ErrorState error={state.error} />
      )}
    </>
  );
}

import { ReceiptTextIcon } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { HydrationBoundary } from "@tanstack/react-query";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { buttonVariants } from "@/components/ui/button";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SalesInvoicesTable } from "@/features/sales";
import {
  SALES_INVOICE_FILTERS,
  canReadSalesFinance,
  canInvoiceAnywhere,
  loadSalesInvoicesScreen,
} from "@/features/sales/server";
import { orgPath } from "@/lib/url/org-path";
import { dateRangeToInstants } from "@/lib/url/filter-fields";
import { parseSearchParams } from "@/lib/url/search-params";
import { DateRangeFilter } from "@/components/patterns/date-range-filter.client";
import { SelectFilter } from "@/components/patterns/select-filter.client";
import { PAYMENT_STATUS_OPTIONS } from "@/domain/payment-status";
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

export const metadata: Metadata = { title: "Sales invoices" };

export default async function SalesinvoicesRoute({
  params,
  searchParams,
}: PageProps<"/[org]/sales/invoices">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSalesFinance(session, organization.id)) {
    return <NoPermission what="viewing sales invoices" />;
  }

  const urlFilters = parseSearchParams(SALES_INVOICE_FILTERS, raw);
  const filters = dateRangeToInstants(urlFilters, organization.timezone);
  const [state, partyOptions, placeOptions, unitOptions] = await Promise.all([
    attempt(() => loadSalesInvoicesScreen(organization.id, filters)),
    attempt(() => loadCustomerFilterOptions(organization.id)),
    attempt(() => loadLocationOptions(organization.id)),
    attempt(() => loadOrgUnitOptions(organization.id)),
  ]);

  return (
    <>
      <PageHeader
        title="Sales invoices"
        description="What customers have been billed."
        actions={
          canInvoiceAnywhere(session, organization.id) ? (
            <Link
              href={orgPath(organization.slug, "/sales/invoices/new")}
              className={buttonVariants({ size: "sm" })}
            >
              <ReceiptTextIcon data-icon="inline-start" />
              New sales invoice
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
        <SelectFilter
          label="Payment"
          param="paymentStatus"
          value={urlFilters.paymentStatus}
          options={PAYMENT_STATUS_OPTIONS}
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
          <SalesInvoicesTable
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

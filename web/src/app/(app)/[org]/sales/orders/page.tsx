import { CustomerFilter } from "@/features/customer/server";
import { SearchBox } from "@/components/patterns/search-box.client";
import { PlusIcon, ZapIcon } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { HydrationBoundary } from "@tanstack/react-query";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { buttonVariants } from "@/components/ui/button";
import { orgPath } from "@/lib/url/org-path";
import { FilterBar } from "@/components/patterns/filter-bar";
import { PageHeader } from "@/components/patterns/page-header";
import { SelectFilter } from "@/components/patterns/select-filter.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { parseSearchParams } from "@/lib/url/search-params";
import { SO_STATUS, SalesOrdersTable } from "@/features/sales";
import {
  SALES_ORDER_FILTERS,
  canReadSales,
  loadSalesOrdersScreen,
  canSellAnywhere,
} from "@/features/sales/server";
import { PlaceFilters } from "@/components/patterns/place-filters";
import {
  loadLocationOptions,
  loadOrgUnitOptions,
  locationFilterOptions,
  orgUnitFilterOptions,
} from "@/features/organization/server";

export const metadata: Metadata = { title: "Sales Orders" };

export default async function SalesOrdersRoute({ params, searchParams }: PageProps<"/[org]/sales/orders">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSales(session, organization.id)) {
    return <NoPermission what="viewing sales orders" />;
  }

  const filters = parseSearchParams(SALES_ORDER_FILTERS, raw);
  const [state, placeOptions, unitOptions] = await Promise.all([
    attempt(() => loadSalesOrdersScreen(organization.id, filters)),
    attempt(() => loadLocationOptions(organization.id)),
    attempt(() => loadOrgUnitOptions(organization.id)),
  ]);

  return (
    <>
      <PageHeader
        title="Sales orders"
        description="Orders from customers: confirm, deliver, invoice."
        actions={
          canSellAnywhere(session, organization.id) ? (
            <div className="flex items-center gap-2">
              <Link
                href={orgPath(organization.slug, "/sales/quick-sale")}
                className={buttonVariants({ size: "sm", variant: "outline" })}
              >
                <ZapIcon data-icon="inline-start" />
                Quick sale
              </Link>
              <Link
                href={orgPath(organization.slug, "/sales/orders/new")}
                className={buttonVariants({ size: "sm" })}
              >
                <PlusIcon data-icon="inline-start" />
                New sales order
              </Link>
            </div>
          ) : null
        }
      />
      <FilterBar>
        <SearchBox label="Find a sales order by number" placeholder="Document number" initial={filters.q} />
        <CustomerFilter session={session} organizationId={organization.id} value={filters.customerId} />
        <SelectFilter
          label="Status"
          param="status"
          value={filters.status}
          options={Object.entries(SO_STATUS).map(([value, meta]) => ({ value, label: meta.label }))}
        />
        <PlaceFilters
          places={placeOptions.ok ? locationFilterOptions(placeOptions.data) : []}
          orgUnits={unitOptions.ok ? orgUnitFilterOptions(unitOptions.data) : []}
          locationId={filters.locationId}
          orgUnitId={filters.orgUnitId}
        />
      </FilterBar>
      {state.ok ? (
        <HydrationBoundary state={state.data}>
          <SalesOrdersTable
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

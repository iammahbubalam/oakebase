import { PackageCheckIcon } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { HydrationBoundary } from "@tanstack/react-query";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { buttonVariants } from "@/components/ui/button";
import { orgPath } from "@/lib/url/org-path";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { GoodsReceiptsTable } from "@/features/purchasing";
import {
  RECEIPT_FILTERS,
  canReadPurchasing,
  canReceivePurchasing,
  loadGoodsReceiptsScreen,
} from "@/features/purchasing/server";
import { dateRangeToInstants } from "@/lib/url/filter-fields";
import { parseSearchParams } from "@/lib/url/search-params";
import { DateRangeFilter } from "@/components/patterns/date-range-filter.client";
import { INVOICE_STATUS_OPTIONS } from "@/domain/invoice-status";
import { FilterBar } from "@/components/patterns/filter-bar";
import { PartyFilter } from "@/components/patterns/party-filter.client";
import { SelectFilter } from "@/components/patterns/select-filter.client";
import { loadWarehouses } from "@/features/organization/server";
import { loadSupplierFilterOptions } from "@/features/supplier/server";

export const metadata: Metadata = { title: "Goods Receipts" };

export default async function GoodsReceiptsRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/receipts">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="viewing goods receipts" />;
  }

  const urlFilters = parseSearchParams(RECEIPT_FILTERS, raw);
  const filters = dateRangeToInstants(urlFilters, organization.timezone);
  const [state, partyOptions, warehouseOptions] = await Promise.all([
    attempt(() => loadGoodsReceiptsScreen(organization.id, filters)),
    attempt(() => loadSupplierFilterOptions(organization.id)),
    attempt(() => loadWarehouses(organization.id)),
  ]);

  return (
    <>
      <PageHeader
        title="Goods receipts"
        description="Goods received against purchase orders."
        actions={
          canReceivePurchasing(session, organization.id) ? (
            <Link
              href={orgPath(organization.slug, "/purchasing/receipts/new")}
              className={buttonVariants({ size: "sm" })}
            >
              <PackageCheckIcon data-icon="inline-start" />
              Receive goods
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
        <SelectFilter
          label="Warehouse"
          param="warehouseId"
          value={urlFilters.warehouseId}
          options={
            warehouseOptions.ok
              ? warehouseOptions.data.map((w) => ({ value: w.id, label: `${w.name} (${w.code})` }))
              : []
          }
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
          <GoodsReceiptsTable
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

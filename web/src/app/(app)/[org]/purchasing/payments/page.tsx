import { SearchBox } from "@/components/patterns/search-box.client";
import { BanknoteIcon } from "lucide-react";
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
import { SupplierPaymentsTable } from "@/features/purchasing";
import {
  PAYMENT_FILTERS,
  canReadPurchasingFinance,
  loadSupplierPaymentsScreen,
  canPayPurchasing,
} from "@/features/purchasing/server";
import { dateRangeToInstants } from "@/lib/url/filter-fields";
import { parseSearchParams } from "@/lib/url/search-params";
import { DateRangeFilter } from "@/components/patterns/date-range-filter.client";
import { FilterBar } from "@/components/patterns/filter-bar";
import { SupplierFilter } from "@/features/supplier/server";

export const metadata: Metadata = { title: "Supplier Payments" };

export default async function SupplierPaymentsRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/payments">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadPurchasingFinance(session, organization.id)) {
    return <NoPermission what="viewing supplier payments" />;
  }

  const urlFilters = parseSearchParams(PAYMENT_FILTERS, raw);
  const filters = dateRangeToInstants(urlFilters, organization.timezone);
  const state = await attempt(() => loadSupplierPaymentsScreen(organization.id, filters));

  return (
    <>
      <PageHeader
        title="Supplier payments"
        description="Money paid to suppliers."
        actions={
          canPayPurchasing(session, organization.id) ? (
            <Link
              href={orgPath(organization.slug, "/purchasing/payments/new")}
              className={buttonVariants({ size: "sm" })}
            >
              <BanknoteIcon data-icon="inline-start" />
              Record payment
            </Link>
          ) : null
        }
      />
      <FilterBar>
        <SearchBox
          label="Find a supplier payment by number"
          placeholder="Document number"
          initial={urlFilters.q}
        />
        <SupplierFilter session={session} organizationId={organization.id} value={urlFilters.supplierId} />
        <DateRangeFilter from={urlFilters.from} to={urlFilters.to} />
      </FilterBar>
      {state.ok ? (
        <HydrationBoundary state={state.data}>
          <SupplierPaymentsTable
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

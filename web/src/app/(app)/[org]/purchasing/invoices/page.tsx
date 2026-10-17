import { SearchBox } from "@/components/patterns/search-box.client";
import { ReceiptTextIcon } from "lucide-react";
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
import { SupplierInvoicesTable } from "@/features/purchasing";
import {
  INVOICE_FILTERS,
  canReadPurchasingFinance,
  loadSupplierInvoicesScreen,
  canInvoicePurchasing,
} from "@/features/purchasing/server";
import { dateRangeToInstants } from "@/lib/url/filter-fields";
import { parseSearchParams } from "@/lib/url/search-params";
import { DateRangeFilter } from "@/components/patterns/date-range-filter.client";
import { SelectFilter } from "@/components/patterns/select-filter.client";
import { PAYMENT_STATUS_OPTIONS } from "@/domain/payment-status";
import { FilterBar } from "@/components/patterns/filter-bar";
import { SupplierFilter } from "@/features/supplier/server";

export const metadata: Metadata = { title: "Supplier Invoices" };

export default async function SupplierInvoicesRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/invoices">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadPurchasingFinance(session, organization.id)) {
    return <NoPermission what="viewing supplier invoices" />;
  }

  const urlFilters = parseSearchParams(INVOICE_FILTERS, raw);
  const filters = dateRangeToInstants(urlFilters, organization.timezone);
  const state = await attempt(() => loadSupplierInvoicesScreen(organization.id, filters));

  return (
    <>
      <PageHeader
        title="Supplier invoices"
        description="What suppliers have billed you."
        actions={
          canInvoicePurchasing(session, organization.id) ? (
            <Link
              href={orgPath(organization.slug, "/purchasing/invoices/new")}
              className={buttonVariants({ size: "sm" })}
            >
              <ReceiptTextIcon data-icon="inline-start" />
              New supplier invoice
            </Link>
          ) : null
        }
      />
      <FilterBar>
        <SearchBox
          label="Find a supplier invoice by number"
          placeholder="Our number or the supplier's"
          initial={urlFilters.q}
        />
        <SupplierFilter session={session} organizationId={organization.id} value={urlFilters.supplierId} />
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
          <SupplierInvoicesTable
            currency={organization.baseCurrency}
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

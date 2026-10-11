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

  const filters = dateRangeToInstants(parseSearchParams(SALES_INVOICE_FILTERS, raw), organization.timezone);
  const state = await attempt(() => loadSalesInvoicesScreen(organization.id, filters));
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Sales invoices" />
        <ErrorState error={state.error} />
      </>
    );
  }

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
      <HydrationBoundary state={state.data}>
        <SalesInvoicesTable
          organizationId={organization.id}
          orgSlug={organization.slug}
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
          filters={filters}
        />
      </HydrationBoundary>
    </>
  );
}

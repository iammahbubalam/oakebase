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

  const filters = dateRangeToInstants(parseSearchParams(INVOICE_FILTERS, raw), organization.timezone);
  const state = await attempt(() => loadSupplierInvoicesScreen(organization.id, filters));
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Supplier invoices" />
        <ErrorState error={state.error} />
      </>
    );
  }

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
      <HydrationBoundary state={state.data}>
        <SupplierInvoicesTable
          currency={organization.baseCurrency}
          organizationId={organization.id}
          orgSlug={organization.slug}
          filters={filters}
        />
      </HydrationBoundary>
    </>
  );
}

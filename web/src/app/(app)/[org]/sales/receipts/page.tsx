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
  canReceiveMoney,
  loadCustomerReceiptsScreen,
} from "@/features/sales/server";
import { orgPath } from "@/lib/url/org-path";
import { dateRangeToInstants } from "@/lib/url/filter-fields";
import { parseSearchParams } from "@/lib/url/search-params";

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

  const filters = dateRangeToInstants(
    parseSearchParams(CUSTOMER_RECEIPT_FILTERS, raw),
    organization.timezone,
  );
  const state = await attempt(() => loadCustomerReceiptsScreen(organization.id, filters));
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Customer receipts" />
        <ErrorState error={state.error} />
      </>
    );
  }

  return (
    <>
      <PageHeader
        title="Customer receipts"
        description="Money received from customers."
        actions={
          canReceiveMoney(session, organization.id) ? (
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
      <HydrationBoundary state={state.data}>
        <CustomerReceiptsTable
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

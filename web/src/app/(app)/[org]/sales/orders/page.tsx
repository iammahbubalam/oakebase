import { PlusIcon } from "lucide-react";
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
import { parseSearchParams } from "@/lib/url/search-params";
import { SalesOrdersTable } from "@/features/sales";
import {
  SALES_ORDER_FILTERS,
  canReadSales,
  loadSalesOrdersScreen,
  canSellAnywhere,
} from "@/features/sales/server";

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
  const state = await attempt(() => loadSalesOrdersScreen(organization.id, filters));
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Sales orders" />
        <ErrorState error={state.error} />
      </>
    );
  }

  return (
    <>
      <PageHeader
        title="Sales orders"
        description="Orders from customers: confirm, deliver, invoice."
        actions={
          canSellAnywhere(session, organization.id) ? (
            <Link
              href={orgPath(organization.slug, "/sales/orders/new")}
              className={buttonVariants({ size: "sm" })}
            >
              <PlusIcon data-icon="inline-start" />
              New sales order
            </Link>
          ) : null
        }
      />
      <HydrationBoundary state={state.data}>
        <SalesOrdersTable
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
          organizationId={organization.id}
          orgSlug={organization.slug}
          filters={filters}
        />
      </HydrationBoundary>
    </>
  );
}

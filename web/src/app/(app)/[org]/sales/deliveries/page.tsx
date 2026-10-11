import { TruckIcon } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { HydrationBoundary } from "@tanstack/react-query";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { buttonVariants } from "@/components/ui/button";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { DeliveriesTable } from "@/features/sales";
import {
  DELIVERY_FILTERS,
  canReadSales,
  canSellAnywhere,
  loadDeliveriesScreen,
} from "@/features/sales/server";
import { orgPath } from "@/lib/url/org-path";
import { dateRangeToInstants } from "@/lib/url/filter-fields";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Deliveries" };

export default async function DeliveriesRoute({
  params,
  searchParams,
}: PageProps<"/[org]/sales/deliveries">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSales(session, organization.id)) {
    return <NoPermission what="viewing deliveries" />;
  }

  const filters = dateRangeToInstants(parseSearchParams(DELIVERY_FILTERS, raw), organization.timezone);
  const state = await attempt(() => loadDeliveriesScreen(organization.id, filters));
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Deliveries" />
        <ErrorState error={state.error} />
      </>
    );
  }

  return (
    <>
      <PageHeader
        title="Deliveries"
        description="Goods that left a warehouse against a sales order."
        actions={
          canSellAnywhere(session, organization.id) ? (
            <Link
              href={orgPath(organization.slug, "/sales/deliveries/new")}
              className={buttonVariants({ size: "sm" })}
            >
              <TruckIcon data-icon="inline-start" />
              Deliver goods
            </Link>
          ) : null
        }
      />
      <HydrationBoundary state={state.data}>
        <DeliveriesTable
          organizationId={organization.id}
          orgSlug={organization.slug}
          timeZone={organization.timezone}
          filters={filters}
        />
      </HydrationBoundary>
    </>
  );
}

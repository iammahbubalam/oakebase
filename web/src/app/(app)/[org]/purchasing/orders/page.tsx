import type { Metadata } from "next";
import { HydrationBoundary } from "@tanstack/react-query";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { PurchaseOrdersTable } from "@/features/purchasing";
import { PO_FILTERS, canReadPurchasing, loadPurchaseOrdersScreen } from "@/features/purchasing/server";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Purchase Orders" };

export default async function PurchaseOrdersRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/orders">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="viewing purchase orders" />;
  }

  const { status } = parseSearchParams(PO_FILTERS, raw);
  const state = await attempt(() => loadPurchaseOrdersScreen(organization.id, status));
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Purchase orders" />
        <ErrorState error={state.error} />
      </>
    );
  }

  return (
    <>
      <PageHeader title="Purchase orders" description="What you have ordered from suppliers." />
      <HydrationBoundary state={state.data}>
        <PurchaseOrdersTable
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
          organizationId={organization.id}
          orgSlug={organization.slug}
          status={status}
        />
      </HydrationBoundary>
    </>
  );
}

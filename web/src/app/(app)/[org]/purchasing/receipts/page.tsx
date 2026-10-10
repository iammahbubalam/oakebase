import type { Metadata } from "next";
import { HydrationBoundary } from "@tanstack/react-query";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { GoodsReceiptsTable } from "@/features/purchasing";
import { RECEIPT_FILTERS, canReadPurchasing, loadGoodsReceiptsScreen } from "@/features/purchasing/server";
import { parseSearchParams } from "@/lib/url/search-params";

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

  const filters = parseSearchParams(RECEIPT_FILTERS, raw);
  const state = await attempt(() => loadGoodsReceiptsScreen(organization.id, filters));
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Goods receipts" />
        <ErrorState error={state.error} />
      </>
    );
  }

  return (
    <>
      <PageHeader
        title="Goods receipts"
        description="Stock received from suppliers, with or without a purchase order."
      />
      <HydrationBoundary state={state.data}>
        <GoodsReceiptsTable
          timeZone={organization.timezone}
          organizationId={organization.id}
          orgSlug={organization.slug}
          filters={filters}
        />
      </HydrationBoundary>
    </>
  );
}

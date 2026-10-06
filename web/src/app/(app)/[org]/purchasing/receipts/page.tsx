import type { Metadata } from "next";
import { HydrationBoundary } from "@tanstack/react-query";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { GoodsReceiptsTable } from "@/features/purchasing";
import { canReadPurchasing, loadGoodsReceiptsScreen } from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Goods Receipts" };

export default async function GoodsReceiptsRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/receipts">) {
  const { org } = await params;
  const { branchId, warehouseId, supplierId, purchaseOrderId, from, to } = await searchParams;

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="viewing goods receipts" />;
  }

  const filters = {
    branchId: typeof branchId === "string" ? branchId : undefined,
    warehouseId: typeof warehouseId === "string" ? warehouseId : undefined,
    supplierId: typeof supplierId === "string" ? supplierId : undefined,
    purchaseOrderId: typeof purchaseOrderId === "string" ? purchaseOrderId : undefined,
    from: typeof from === "string" ? from : undefined,
    to: typeof to === "string" ? to : undefined,
  };

  const state = await attempt(() => loadGoodsReceiptsScreen(organization.id, filters));
  if (!state.ok) return null;

  return (
    <HydrationBoundary state={state.data}>
      <GoodsReceiptsTable organizationId={organization.id} orgSlug={organization.slug} filters={filters} />
    </HydrationBoundary>
  );
}

import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { AdjustmentForm } from "@/features/inventory";
import { canAdjustInventory, loadAdjustmentReferences } from "@/features/inventory/server";

export const metadata: Metadata = { title: "New stock adjustment" };

export default async function NewAdjustmentRoute({
  params,
  searchParams,
}: PageProps<"/[org]/inventory/adjustments/new">) {
  const { org } = await params;
  const { warehouseId, productId } = await searchParams;

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canAdjustInventory(session, organization.id)) {
    return <NoPermission what="recording stock adjustments" />;
  }

  const { warehouses, products } = await loadAdjustmentReferences(organization.id);

  return (
    <AdjustmentForm
      organizationId={organization.id}
      orgSlug={organization.slug}
      timeZone={organization.timezone}
      warehouses={warehouses}
      products={products}
      defaultWarehouseId={typeof warehouseId === "string" ? warehouseId : undefined}
      defaultProductId={typeof productId === "string" ? productId : undefined}
    />
  );
}

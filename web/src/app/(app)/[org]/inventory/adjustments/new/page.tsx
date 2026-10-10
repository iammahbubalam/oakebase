import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { AdjustmentForm } from "@/features/inventory";
import { canAdjustAnywhere, canAdjustAt, loadAdjustmentReferences } from "@/features/inventory/server";

export const metadata: Metadata = { title: "New stock adjustment" };

export default async function NewAdjustmentRoute({
  params,
  searchParams,
}: PageProps<"/[org]/inventory/adjustments/new">) {
  const [{ org }, { warehouseId, productId }] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canAdjustAnywhere(session, organization.id)) {
    return <NoPermission what="recording stock adjustments" />;
  }

  const references = await attempt(() => loadAdjustmentReferences(organization.id));
  if (!references.ok) return <ErrorState error={references.error} />;
  const { warehouses, products } = references.data;

  return (
    <AdjustmentForm
      organizationId={organization.id}
      orgSlug={organization.slug}
      timeZone={organization.timezone}
      // Only the warehouses this user may adjust (INVENTORY.ADJUST is a warehouse-scope permission).
      warehouses={warehouses.filter((w) => canAdjustAt(session, organization.id, w.id))}
      products={products}
      defaultWarehouseId={typeof warehouseId === "string" ? warehouseId : undefined}
      defaultProductId={typeof productId === "string" ? productId : undefined}
    />
  );
}

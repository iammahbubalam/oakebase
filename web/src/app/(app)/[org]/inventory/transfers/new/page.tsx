import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { TransferForm } from "@/features/inventory";
import { canTransferAnywhere, canTransferAt, loadAdjustmentReferences } from "@/features/inventory/server";

export const metadata: Metadata = { title: "New stock transfer" };

export default async function NewTransferRoute({
  params,
  searchParams,
}: PageProps<"/[org]/inventory/transfers/new">) {
  const [{ org }, { fromWarehouseId, productId }] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canTransferAnywhere(session, organization.id)) {
    return <NoPermission what="transferring stock" />;
  }

  const references = await attempt(() => loadAdjustmentReferences(organization.id));
  if (!references.ok) return <ErrorState error={references.error} />;
  const { warehouses, products } = references.data;

  return (
    <TransferForm
      organizationId={organization.id}
      orgSlug={organization.slug}
      timeZone={organization.timezone}
      // Both ends of a transfer need INVENTORY.TRANSFER at their warehouse (requireWarehouseTransferable).
      warehouses={warehouses.filter((w) => canTransferAt(session, organization.id, w.id))}
      products={products}
      defaultFromWarehouseId={typeof fromWarehouseId === "string" ? fromWarehouseId : undefined}
      defaultProductId={typeof productId === "string" ? productId : undefined}
    />
  );
}

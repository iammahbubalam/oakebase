import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { TransferForm } from "@/features/inventory";
import { canReadInventory, loadAdjustmentReferences } from "@/features/inventory/server";

export const metadata: Metadata = { title: "New stock transfer" };

export default async function NewTransferRoute({
  params,
  searchParams,
}: PageProps<"/[org]/inventory/transfers/new">) {
  const { org } = await params;
  const { fromWarehouseId, productId } = await searchParams;

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadInventory(session, organization.id)) {
    return <NoPermission what="transferring stock" />;
  }

  const { warehouses, products } = await loadAdjustmentReferences(organization.id);

  return (
    <TransferForm
      organizationId={organization.id}
      orgSlug={organization.slug}
      timeZone={organization.timezone}
      warehouses={warehouses}
      products={products}
      defaultFromWarehouseId={typeof fromWarehouseId === "string" ? fromWarehouseId : undefined}
      defaultProductId={typeof productId === "string" ? productId : undefined}
    />
  );
}

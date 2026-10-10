import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { GoodsReceiptDetailView } from "@/features/purchasing";
import {
  canInvoicePurchasing,
  canReadPurchasing,
  canReceiveAt,
  loadGoodsReceiptDetail,
} from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Goods Receipt Detail" };

export default async function GoodsReceiptDetailRoute({
  params,
}: PageProps<"/[org]/purchasing/receipts/[id]">) {
  const { org, id } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="viewing goods receipts" />;
  }

  const receipt = await attempt(() => loadGoodsReceiptDetail(organization.id, id));
  if (!receipt.ok) return <ErrorState error={receipt.error} />;

  return (
    <GoodsReceiptDetailView
      currency={organization.baseCurrency}
      timeZone={organization.timezone}
      receipt={receipt.data}
      organizationId={organization.id}
      orgSlug={organization.slug}
      canReceive={canReceiveAt(session, organization.id, receipt.data.warehouseId)}
      canInvoice={canInvoicePurchasing(session, organization.id)}
    />
  );
}

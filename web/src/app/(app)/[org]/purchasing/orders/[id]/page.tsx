import { RecordedBy } from "@/features/identity/server";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { PurchaseOrderDetail } from "@/features/purchasing";
import {
  canApprovePurchasing,
  canManagePurchasing,
  canReadPurchasing,
  canReceivePurchasing,
  loadPurchaseOrderDetail,
} from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Purchase Order Detail" };

export default async function PurchaseOrderDetailRoute({
  params,
}: PageProps<"/[org]/purchasing/orders/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="viewing purchase orders" />;
  }

  const order = await attempt(() => loadPurchaseOrderDetail(organization.id, id));
  if (!order.ok) return <ErrorState error={order.error} />;

  return (
    <>
      <PurchaseOrderDetail
        currency={organization.baseCurrency}
        timeZone={organization.timezone}
        order={order.data}
        organizationId={organization.id}
        orgSlug={organization.slug}
        canApprove={canApprovePurchasing(session, organization.id)}
        canManage={canManagePurchasing(session, organization.id)}
        canReceive={canReceivePurchasing(session, organization.id)}
      />
      <RecordedBy session={session} organizationId={organization.id} userId={order.data.createdBy} />
    </>
  );
}

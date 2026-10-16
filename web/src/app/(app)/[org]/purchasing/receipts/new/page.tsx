import Link from "next/link";
import type { Metadata } from "next";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { ReceivableOrders, ReceiveForm } from "@/features/purchasing";
import {
  RECEIVING_FIX,
  canReceiveAt,
  canReceivePurchasing,
  canReceiveStatus,
  loadReceivableOrders,
  loadReceiveContext,
} from "@/features/purchasing/server";
import { CapabilityNotice } from "@/components/patterns/capability-notice";
import { hasUsablePlace, loadPlaceChoices } from "@/features/organization/server";
import { orgPath } from "@/lib/url/org-path";

export const metadata: Metadata = { title: "Receive goods" };

/**
 * Two steps in one route: no `?purchaseOrderId=` → choose which approved order the goods are for;
 * with it → the form, pre-filled with what that order still has open.
 */
export default async function ReceiveGoodsRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/receipts/new">) {
  const [{ org }, query] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReceivePurchasing(session, organization.id)) {
    return <NoPermission what="receiving goods" />;
  }

  const purchaseOrderId = typeof query.purchaseOrderId === "string" ? query.purchaseOrderId : undefined;

  if (!purchaseOrderId) {
    const orders = await attempt(() => loadReceivableOrders(organization.id));
    return (
      <>
        <PageHeader title="Receive goods" description="Choose the approved order the delivery is for." />
        {orders.ok ? (
          <ReceivableOrders
            orders={orders.data}
            orgSlug={organization.slug}
            timeZone={organization.timezone}
          />
        ) : (
          <ErrorState error={orders.error} />
        )}
      </>
    );
  }

  const context = await attempt(() => loadReceiveContext(organization.id, purchaseOrderId));
  if (!context.ok) {
    return (
      <>
        <PageHeader title="Receive goods" />
        <ErrorState error={context.error} />
      </>
    );
  }
  const { order, lines } = context.data;
  const backToOrder = orgPath(organization.slug, `/purchasing/orders/${order.id}`);

  if (!canReceiveStatus(order.status) || lines.length === 0) {
    return (
      <>
        <PageHeader title={`Receive goods for ${order.poNo}`} />
        <EmptyState
          title={
            lines.length === 0 && canReceiveStatus(order.status)
              ? "Everything on this order has been received."
              : "This order cannot be received right now."
          }
        >
          Goods can be received against an approved or partly received order.{" "}
          <Link href={backToOrder} className="underline underline-offset-4">
            Back to {order.poNo}
          </Link>
        </EmptyState>
      </>
    );
  }

  const places = await loadPlaceChoices(organization.id, {
    capability: "RECEIVE",
    notSetUp: "isn't set up to receive goods",
    permitted: (locationId) => canReceiveAt(session, organization.id, locationId),
  });
  if (!hasUsablePlace(places)) {
    return (
      <>
        <PageHeader title={`Receive goods for ${order.poNo}`} />
        <CapabilityNotice what="No place is set up to receive goods yet." fix={RECEIVING_FIX} />
      </>
    );
  }
  return (
    <>
      <PageHeader
        title="Receive goods"
        description="Check what arrived. Everything still open is pre-filled."
      />
      <ReceiveForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        currency={organization.baseCurrency}
        order={{ id: order.id, poNo: order.poNo, supplierName: order.supplierName }}
        lines={lines}
        places={places}
      />
    </>
  );
}

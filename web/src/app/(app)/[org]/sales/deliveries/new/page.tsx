import Link from "next/link";
import type { Metadata } from "next";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { DeliverForm, DeliverableOrders } from "@/features/sales";
import {
  canDeliverStatus,
  canSellAnywhere,
  canSellSales,
  loadDeliverContext,
  loadDeliverableOrders,
} from "@/features/sales/server";
import { orgPath } from "@/lib/url/org-path";

export const metadata: Metadata = { title: "Deliver goods" };

/**
 * Two steps in one route: no `?salesOrderId=` → choose which confirmed order the goods are for; with it →
 * the form, pre-filled with what that order still has open.
 */
export default async function DeliverGoodsRoute({
  params,
  searchParams,
}: PageProps<"/[org]/sales/deliveries/new">) {
  const [{ org }, query] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canSellAnywhere(session, organization.id)) {
    return <NoPermission what="delivering goods" />;
  }

  const salesOrderId = typeof query.salesOrderId === "string" ? query.salesOrderId : undefined;
  if (!salesOrderId) {
    const orders = await attempt(() => loadDeliverableOrders(organization.id));
    return (
      <>
        <PageHeader title="Deliver goods" description="Choose the confirmed order the delivery is for." />
        {orders.ok ? (
          <DeliverableOrders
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

  const context = await attempt(() => loadDeliverContext(organization.id, salesOrderId));
  if (!context.ok) {
    return (
      <>
        <PageHeader title="Deliver goods" />
        <ErrorState error={context.error} />
      </>
    );
  }
  const { order, lines } = context.data;
  const orderPath = orgPath(organization.slug, `/sales/orders/${order.id}`);

  if (!canSellSales(session, organization.id, order.warehouseId)) {
    return <NoPermission what={`delivering from ${order.warehouseCode}`} />;
  }
  if (!canDeliverStatus(order.status) || lines.length === 0) {
    return (
      <>
        <PageHeader title={`Deliver goods for ${order.orderNo}`} />
        <EmptyState
          title={
            canDeliverStatus(order.status)
              ? "Everything on this order has been delivered."
              : "This order cannot be delivered right now."
          }
        >
          Goods can be delivered against a confirmed or partly delivered order.{" "}
          <Link href={orderPath} className="underline underline-offset-4">
            Back to {order.orderNo}
          </Link>
        </EmptyState>
      </>
    );
  }

  return (
    <>
      <PageHeader
        title="Deliver goods"
        description="Check what is leaving. Everything still open is pre-filled."
      />
      <DeliverForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        currency={organization.baseCurrency}
        order={{
          id: order.id,
          orderNo: order.orderNo,
          customerName: order.customerName,
          warehouseCode: order.warehouseCode,
        }}
        lines={lines}
      />
    </>
  );
}

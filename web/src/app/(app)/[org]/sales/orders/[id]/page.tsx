import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SalesOrderDetailView } from "@/features/sales";
import { canReadSales, loadSalesOrderDetail } from "@/features/sales/server";

export const metadata: Metadata = { title: "Sales Order Detail" };

export default async function SalesOrderDetailRoute({ params }: PageProps<"/[org]/sales/orders/[id]">) {
  const { org, id } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadSales(session, organization.id)) {
    return <NoPermission what="viewing sales orders" />;
  }

  const order = await attempt(() => loadSalesOrderDetail(id));
  if (!order.ok) return <ErrorState error={order.error} />;

  return <SalesOrderDetailView order={order.data} organizationId={organization.id} />;
}

import type { Metadata } from "next";
import { HydrationBoundary } from "@tanstack/react-query";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SalesOrdersTable, type SOStatus } from "@/features/sales";
import { canReadSales, loadSalesOrdersScreen } from "@/features/sales/server";

export const metadata: Metadata = { title: "Sales Orders" };

export default async function SalesOrdersRoute({ params, searchParams }: PageProps<"/[org]/sales/orders">) {
  const { org } = await params;
  const { warehouseId, customerId, status, from, to } = await searchParams;

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadSales(session, organization.id)) {
    return <NoPermission what="viewing sales orders" />;
  }

  const filters = {
    warehouseId: typeof warehouseId === "string" ? warehouseId : undefined,
    customerId: typeof customerId === "string" ? customerId : undefined,
    status: typeof status === "string" ? (status as SOStatus) : undefined,
    from: typeof from === "string" ? from : undefined,
    to: typeof to === "string" ? to : undefined,
  };

  const state = await attempt(() => loadSalesOrdersScreen(organization.id, filters));
  if (!state.ok) return null;

  return (
    <HydrationBoundary state={state.data}>
      <SalesOrdersTable organizationId={organization.id} orgSlug={organization.slug} filters={filters} />
    </HydrationBoundary>
  );
}

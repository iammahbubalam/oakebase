import { RecordedBy } from "@/features/identity/server";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SalesOrderDetailView } from "@/features/sales";
import { canManageSales, canReadSales, canSellSales, loadSalesOrderDetail } from "@/features/sales/server";
import { loadOrgUnitNames, orgUnitNameOf } from "@/features/organization/server";

export const metadata: Metadata = { title: "Sales Order Detail" };

export default async function SalesOrderDetailRoute({ params }: PageProps<"/[org]/sales/orders/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSales(session, organization.id)) {
    return <NoPermission what="viewing sales orders" />;
  }

  const order = await attempt(() => loadSalesOrderDetail(organization.id, id));
  if (!order.ok) return <ErrorState error={order.error} />;

  const unitNames = await loadOrgUnitNames(organization.id);
  return (
    <>
      <SalesOrderDetailView
        orgUnitName={orgUnitNameOf(unitNames, order.data.orgUnitId)}
        currency={organization.baseCurrency}
        timeZone={organization.timezone}
        order={order.data}
        organizationId={organization.id}
        orgSlug={organization.slug}
        canConfirm={canSellSales(session, organization.id, order.data.locationId)}
        canManage={canManageSales(session, organization.id, order.data.locationId)}
      />
      <RecordedBy session={session} organizationId={organization.id} userId={order.data.createdBy} />
    </>
  );
}

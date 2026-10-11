import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { loadUnitOptions } from "@/features/catalog/server";
import { QuickSaleForm } from "@/features/sales";
import {
  canReceiveMoney,
  canSellAnywhere,
  canSellSales,
  loadSalesOrderReferences,
} from "@/features/sales/server";

export const metadata: Metadata = { title: "Quick sale" };

export default async function QuickSaleRoute({ params }: PageProps<"/[org]/sales/quick-sale">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canSellAnywhere(session, organization.id)) {
    return <NoPermission what="recording sales" />;
  }

  const [references, units] = await Promise.all([
    attempt(() => loadSalesOrderReferences(organization.id)),
    attempt(() => loadUnitOptions()),
  ]);
  if (!references.ok) {
    return (
      <>
        <PageHeader title="Quick sale" />
        <ErrorState error={references.error} />
      </>
    );
  }
  const { customers, branches, warehouses, products } = references.data;

  return (
    <>
      <PageHeader
        title="Quick sale"
        description="Sell at the counter in one step: order, delivery and invoice are created together, and the receipt too when the customer pays now."
      />
      <QuickSaleForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        currency={organization.baseCurrency}
        customers={customers}
        branches={branches}
        // Only the warehouses this user may sell from (SALES.SELL is a warehouse-scope permission).
        warehouses={warehouses.filter((w) => canSellSales(session, organization.id, w.id))}
        products={products}
        units={units.ok ? units.data : []}
        canTakePayment={canReceiveMoney(session, organization.id)}
      />
    </>
  );
}

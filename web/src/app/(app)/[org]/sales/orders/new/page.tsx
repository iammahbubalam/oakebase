import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { loadUnitOptions } from "@/features/catalog/server";
import { SalesOrderForm } from "@/features/sales";
import { canSellAnywhere, canSellSales, loadSalesOrderReferences } from "@/features/sales/server";

export const metadata: Metadata = { title: "New sales order" };

export default async function NewSalesOrderRoute({
  params,
  searchParams,
}: PageProps<"/[org]/sales/orders/new">) {
  const [{ org }, query] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canSellAnywhere(session, organization.id)) {
    return <NoPermission what="creating sales orders" />;
  }

  const [references, units] = await Promise.all([
    attempt(() => loadSalesOrderReferences(organization.id)),
    attempt(() => loadUnitOptions()),
  ]);
  if (!references.ok) {
    return (
      <>
        <PageHeader title="New sales order" />
        <ErrorState error={references.error} />
      </>
    );
  }
  const { customers, branches, warehouses, products } = references.data;

  return (
    <>
      <PageHeader
        title="New sales order"
        description="Saved as a draft. Confirm it on the next page to check credit and reserve the stock."
      />
      <SalesOrderForm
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
        defaultCustomerId={typeof query.customerId === "string" ? query.customerId : undefined}
      />
    </>
  );
}

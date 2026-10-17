import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { loadUnitOptions } from "@/features/catalog/server";
import { loadCustomerOption } from "@/features/customer/server";
import { isUuid } from "@/lib/url/ids";
import { CapabilityNotice } from "@/components/patterns/capability-notice";
import { hasUsablePlace, loadPlaceChoices } from "@/features/organization/server";
import { SELLING_FIX } from "@/features/sales/server";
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

  const customerId =
    typeof query.customerId === "string" && isUuid(query.customerId) ? query.customerId : undefined;
  const [references, units, defaultCustomer] = await Promise.all([
    attempt(() => loadSalesOrderReferences(organization.id)),
    attempt(() => loadUnitOptions()),
    attempt(() =>
      customerId ? loadCustomerOption(organization.id, customerId) : Promise.resolve(undefined),
    ),
  ]);
  if (!references.ok) {
    return (
      <>
        <PageHeader title="New sales order" />
        <ErrorState error={references.error} />
      </>
    );
  }
  const { products } = references.data;

  // Two keys (rule 18): a place the person may not sell at is not listed; one not set up to sell is, disabled with the reason.
  const places = await loadPlaceChoices(organization.id, {
    capability: "SELL",
    notSetUp: "isn't set up to sell",
    permitted: (locationId) => canSellSales(session, organization.id, locationId),
  });
  if (!hasUsablePlace(places)) {
    return (
      <>
        <PageHeader title="New sales order" />
        <CapabilityNotice what="No place is set up to sell yet." fix={SELLING_FIX} />
      </>
    );
  }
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
        places={places}
        products={products}
        units={units.ok ? units.data : []}
        defaultCustomer={defaultCustomer.ok ? defaultCustomer.data : undefined}
      />
    </>
  );
}

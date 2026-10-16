import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { loadUnitOptions } from "@/features/catalog/server";
import { CapabilityNotice } from "@/components/patterns/capability-notice";
import { hasUsablePlace, loadPlaceChoices } from "@/features/organization/server";
import { QuickSaleForm } from "@/features/sales";
import {
  canReceiveMoney,
  canSellAnywhere,
  SELLING_FIX,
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
  const { customers, products } = references.data;

  // Two keys (rule 18): a place the person may not sell at is not listed; one not set up to sell is, disabled with the reason.
  const places = await loadPlaceChoices(organization.id, {
    capability: "SELL",
    notSetUp: "isn't set up to sell",
    permitted: (locationId) => canSellSales(session, organization.id, locationId),
  });
  if (!hasUsablePlace(places)) {
    return (
      <>
        <PageHeader title="Quick sale" />
        <CapabilityNotice what="No place is set up to sell yet." fix={SELLING_FIX} />
      </>
    );
  }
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
        places={places}
        products={products}
        units={units.ok ? units.data : []}
        paymentPlaceIds={places
          .filter((p) => canReceiveMoney(session, organization.id, p.id))
          .map((p) => p.id)}
      />
    </>
  );
}

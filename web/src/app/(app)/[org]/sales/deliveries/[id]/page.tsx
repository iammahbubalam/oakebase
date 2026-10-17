import { RecordedBy } from "@/features/identity/server";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { DeliveryDetailView } from "@/features/sales";
import { canInvoiceSales, canReadSales, canSellSales, loadDeliveryDetail } from "@/features/sales/server";
import { DocumentJournalSection, canReadAccounting } from "@/features/accounting/server";
import { Suspense } from "react";
import { loadOrgUnitNames, orgUnitNameOf } from "@/features/organization/server";

export const metadata: Metadata = { title: "Delivery" };

export default async function DeliveryRoute({ params }: PageProps<"/[org]/sales/deliveries/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSales(session, organization.id)) {
    return <NoPermission what="viewing deliveries" />;
  }

  const loaded = await attempt(() => loadDeliveryDetail(organization.id, id));
  if (!loaded.ok) return <ErrorState error={loaded.error} />;
  const { delivery, reversal, baseUnits } = loaded.data;

  const unitNames = await loadOrgUnitNames(organization.id);
  return (
    <>
      <DeliveryDetailView
        orgUnitName={orgUnitNameOf(unitNames, delivery.orgUnitId)}
        delivery={delivery}
        reversal={reversal}
        baseUnits={baseUnits}
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        canReverse={canSellSales(session, organization.id, delivery.locationId)}
        canInvoice={canInvoiceSales(session, organization.id, delivery.locationId)}
      />
      <RecordedBy session={session} organizationId={organization.id} userId={delivery.createdBy} />
      <Suspense fallback={null}>
        <DocumentJournalSection
          canRead={canReadAccounting(session, organization.id)}
          organizationId={organization.id}
          orgSlug={organization.slug}
          sourceDocType="DELIVERY"
          sourceDocId={delivery.id}
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
        />
      </Suspense>
    </>
  );
}

import { RecordedBy } from "@/features/identity/server";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { GoodsReceiptDetailView } from "@/features/purchasing";
import {
  canInvoicePurchasing,
  canReadPurchasing,
  canReceiveAt,
  loadGoodsReceiptDetail,
} from "@/features/purchasing/server";
import { DocumentJournalSection, canReadAccounting } from "@/features/accounting/server";
import { Suspense } from "react";
import { loadOrgUnitNames, orgUnitNameOf } from "@/features/organization/server";

export const metadata: Metadata = { title: "Goods Receipt Detail" };

export default async function GoodsReceiptDetailRoute({
  params,
}: PageProps<"/[org]/purchasing/receipts/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="viewing goods receipts" />;
  }

  const loaded = await attempt(() => loadGoodsReceiptDetail(organization.id, id));
  if (!loaded.ok) return <ErrorState error={loaded.error} />;
  const { receipt, reversal, baseUnits } = loaded.data;

  const unitNames = await loadOrgUnitNames(organization.id);
  return (
    <>
      <GoodsReceiptDetailView
        orgUnitName={orgUnitNameOf(unitNames, receipt.orgUnitId)}
        currency={organization.baseCurrency}
        timeZone={organization.timezone}
        receipt={receipt}
        reversal={reversal}
        baseUnits={baseUnits}
        organizationId={organization.id}
        orgSlug={organization.slug}
        canReceive={canReceiveAt(session, organization.id, receipt.location.id)}
        canInvoice={canInvoicePurchasing(session, organization.id)}
      />
      <RecordedBy session={session} organizationId={organization.id} userId={receipt.createdBy} />
      <Suspense fallback={null}>
        <DocumentJournalSection
          canRead={canReadAccounting(session, organization.id)}
          organizationId={organization.id}
          orgSlug={organization.slug}
          sourceDocType="GRN"
          sourceDocId={receipt.id}
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
        />
      </Suspense>
    </>
  );
}

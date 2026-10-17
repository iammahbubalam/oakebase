import { RecordedBy } from "@/features/identity/server";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { CustomerReceiptDetailView } from "@/features/sales";
import { canReadSalesFinance, loadCustomerReceiptDetail } from "@/features/sales/server";
import { DocumentJournalSection, canReadAccounting } from "@/features/accounting/server";
import { Suspense } from "react";
import { loadOrgUnitNames, orgUnitNameOf } from "@/features/organization/server";

export const metadata: Metadata = { title: "Customer receipt" };

export default async function CustomerReceiptRoute({ params }: PageProps<"/[org]/sales/receipts/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSalesFinance(session, organization.id)) {
    return <NoPermission what="viewing customer receipts" />;
  }

  const receipt = await attempt(() => loadCustomerReceiptDetail(organization.id, id));
  if (!receipt.ok) return <ErrorState error={receipt.error} />;

  const unitNames = await loadOrgUnitNames(organization.id);
  return (
    <>
      <CustomerReceiptDetailView
        orgUnitName={orgUnitNameOf(unitNames, receipt.data.orgUnitId)}
        receipt={receipt.data}
        orgSlug={organization.slug}
        currency={organization.baseCurrency}
        timeZone={organization.timezone}
      />
      <RecordedBy session={session} organizationId={organization.id} userId={receipt.data.createdBy} />
      <Suspense fallback={null}>
        <DocumentJournalSection
          canRead={canReadAccounting(session, organization.id)}
          organizationId={organization.id}
          orgSlug={organization.slug}
          sourceDocType="RECEIPT"
          sourceDocId={receipt.data.id}
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
        />
      </Suspense>
    </>
  );
}

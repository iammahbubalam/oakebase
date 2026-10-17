import { RecordedBy } from "@/features/identity/server";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SalesInvoiceDetailView } from "@/features/sales";
import { canReadSalesFinance, canReceiveMoney, loadSalesInvoiceDetail } from "@/features/sales/server";
import { DocumentJournalSection, canReadAccounting } from "@/features/accounting/server";
import { Suspense } from "react";
import { loadOrgUnitNames, orgUnitNameOf } from "@/features/organization/server";

export const metadata: Metadata = { title: "Sales invoice" };

export default async function SalesInvoiceRoute({ params }: PageProps<"/[org]/sales/invoices/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSalesFinance(session, organization.id)) {
    return <NoPermission what="viewing sales invoices" />;
  }

  const invoice = await attempt(() => loadSalesInvoiceDetail(organization.id, id));
  if (!invoice.ok) return <ErrorState error={invoice.error} />;

  const unitNames = await loadOrgUnitNames(organization.id);
  return (
    <>
      <SalesInvoiceDetailView
        orgUnitName={orgUnitNameOf(unitNames, invoice.data.orgUnitId)}
        invoice={invoice.data}
        orgSlug={organization.slug}
        currency={organization.baseCurrency}
        timeZone={organization.timezone}
        canReceive={canReceiveMoney(session, organization.id, invoice.data.locationId)}
      />
      <RecordedBy session={session} organizationId={organization.id} userId={invoice.data.createdBy} />
      <Suspense fallback={null}>
        <DocumentJournalSection
          canRead={canReadAccounting(session, organization.id)}
          organizationId={organization.id}
          orgSlug={organization.slug}
          sourceDocType="SALES_INVOICE"
          sourceDocId={invoice.data.id}
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
        />
      </Suspense>
    </>
  );
}

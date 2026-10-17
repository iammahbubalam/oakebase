import { RecordedBy } from "@/features/identity/server";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SupplierInvoiceDetailView } from "@/features/purchasing";
import {
  canReadPurchasingFinance,
  loadSupplierInvoiceDetail,
  canPayPurchasing,
} from "@/features/purchasing/server";
import { DocumentJournalSection, canReadAccounting } from "@/features/accounting/server";
import { Suspense } from "react";

export const metadata: Metadata = { title: "Supplier Invoice Detail" };

export default async function SupplierInvoiceDetailRoute({
  params,
}: PageProps<"/[org]/purchasing/invoices/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasingFinance(session, organization.id)) {
    return <NoPermission what="viewing supplier invoices" />;
  }

  const invoice = await attempt(() => loadSupplierInvoiceDetail(organization.id, id));
  if (!invoice.ok) return <ErrorState error={invoice.error} />;

  return (
    <>
      <SupplierInvoiceDetailView
        orgSlug={organization.slug}
        canPay={canPayPurchasing(session, organization.id)}
        currency={organization.baseCurrency}

        invoice={invoice.data}
      />
      <RecordedBy session={session} organizationId={organization.id} userId={invoice.data.createdBy} />
      <Suspense fallback={null}>
        <DocumentJournalSection
          canRead={canReadAccounting(session, organization.id)}
          organizationId={organization.id}
          orgSlug={organization.slug}
          sourceDocType="SUPPLIER_INVOICE"
          sourceDocId={invoice.data.id}
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
        />
      </Suspense>
    </>
  );
}

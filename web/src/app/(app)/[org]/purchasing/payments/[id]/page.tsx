import { RecordedBy } from "@/features/identity/server";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SupplierPaymentDetailView } from "@/features/purchasing";
import { canReadPurchasingFinance, loadSupplierPaymentDetail } from "@/features/purchasing/server";
import { DocumentJournalSection, canReadAccounting } from "@/features/accounting/server";
import { Suspense } from "react";

export const metadata: Metadata = { title: "Supplier Payment Detail" };

export default async function SupplierPaymentDetailRoute({
  params,
}: PageProps<"/[org]/purchasing/payments/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasingFinance(session, organization.id)) {
    return <NoPermission what="viewing supplier payments" />;
  }

  const payment = await attempt(() => loadSupplierPaymentDetail(organization.id, id));
  if (!payment.ok) return <ErrorState error={payment.error} />;

  return (
    <>
      <SupplierPaymentDetailView
        currency={organization.baseCurrency}
        timeZone={organization.timezone}
        payment={payment.data}
      />
      <RecordedBy session={session} organizationId={organization.id} userId={payment.data.createdBy} />
      <Suspense fallback={null}>
        <DocumentJournalSection
          canRead={canReadAccounting(session, organization.id)}
          organizationId={organization.id}
          orgSlug={organization.slug}
          sourceDocType="PAYMENT"
          sourceDocId={payment.data.id}
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
        />
      </Suspense>
    </>
  );
}

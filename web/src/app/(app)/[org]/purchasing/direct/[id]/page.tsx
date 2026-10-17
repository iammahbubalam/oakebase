import { RecordedBy } from "@/features/identity/server";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { DirectPurchaseDetailView } from "@/features/purchasing";
import { canReadPurchasing, loadDirectPurchaseDetail, canPayPurchasing } from "@/features/purchasing/server";
import { DocumentJournalSection, canReadAccounting } from "@/features/accounting/server";
import { Suspense } from "react";
import { loadOrgUnitNames, orgUnitNameOf } from "@/features/organization/server";

export const metadata: Metadata = { title: "Direct Purchase Detail" };

export default async function DirectPurchaseDetailRoute({
  params,
}: PageProps<"/[org]/purchasing/direct/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="viewing direct purchases" />;
  }

  const directPurchase = await attempt(() => loadDirectPurchaseDetail(organization.id, id));
  if (!directPurchase.ok) return <ErrorState error={directPurchase.error} />;

  const unitNames = await loadOrgUnitNames(organization.id);
  return (
    <>
      <DirectPurchaseDetailView
        orgUnitName={orgUnitNameOf(unitNames, directPurchase.data.orgUnitId)}
        orgSlug={organization.slug}
        canPay={canPayPurchasing(session, organization.id)}
        currency={organization.baseCurrency}
        timeZone={organization.timezone}
        directPurchase={directPurchase.data}
      />
      <RecordedBy session={session} organizationId={organization.id} userId={directPurchase.data.createdBy} />
      <Suspense fallback={null}>
        <DocumentJournalSection
          canRead={canReadAccounting(session, organization.id)}
          organizationId={organization.id}
          orgSlug={organization.slug}
          sourceDocType="DIRECT_PURCHASE"
          sourceDocId={directPurchase.data.id}
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
        />
      </Suspense>
    </>
  );
}

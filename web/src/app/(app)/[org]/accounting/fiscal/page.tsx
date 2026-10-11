import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { todayDateString } from "@/domain/datetime";
import { FiscalPage } from "@/features/accounting";
import {
  canClosePeriods,
  canManageAccounts,
  canReadAccounting,
  loadFiscalYears,
  nextYearStart,
} from "@/features/accounting/server";

export const metadata: Metadata = { title: "Fiscal calendar" };

export default async function FiscalRoute({ params }: PageProps<"/[org]/accounting/fiscal">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadAccounting(session, organization.id)) {
    return <NoPermission what="viewing the fiscal calendar" />;
  }

  const years = await attempt(() => loadFiscalYears(organization.id));
  if (!years.ok) {
    return (
      <>
        <PageHeader title="Fiscal calendar" />
        <ErrorState error={years.error} />
      </>
    );
  }
  return (
    <FiscalPage
      organizationId={organization.id}
      orgSlug={organization.slug}
      years={years.data}
      suggestedStart={
        nextYearStart(years.data) ?? todayDateString(organization.timezone).slice(0, 4) + "-01-01"
      }
      canCreate={canManageAccounts(session, organization.id)}
      canClose={canClosePeriods(session, organization.id)}
      timeZone={organization.timezone}
    />
  );
}

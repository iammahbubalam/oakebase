import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { JournalForm } from "@/features/accounting";
import { canPostJournal, loadAccounts } from "@/features/accounting/server";
import { loadLocationOptions, loadOrgUnitOptions, selectableLocations } from "@/features/organization/server";

export const metadata: Metadata = { title: "New journal entry" };

export default async function NewJournalEntryRoute({ params }: PageProps<"/[org]/accounting/journal/new">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canPostJournal(session, organization.id)) {
    return <NoPermission what="posting journal entries" />;
  }

  const [accounts, locations, orgUnits] = await Promise.all([
    attempt(() => loadAccounts(organization.id, "ACTIVE")),
    attempt(() => loadLocationOptions(organization.id)),
    attempt(() => loadOrgUnitOptions(organization.id)),
  ]);
  if (!accounts.ok) return <ErrorState error={accounts.error} />;
  if (!locations.ok) return <ErrorState error={locations.error} />;

  return (
    <>
      <PageHeader
        title="New journal entry"
        description="Debits and credits must be equal. Posting needs an open fiscal period for the date."
      />
      <JournalForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        currency={organization.baseCurrency}
        places={selectableLocations(locations.data).map((p) => ({
          id: p.id,
          label: p.label,
          depth: p.depth,
        }))}
        orgUnits={
          orgUnits.ok
            ? orgUnits.data
                .filter((u) => u.status === "ACTIVE")
                .map((u) => ({ id: u.id, label: u.label, depth: u.depth }))
            : []
        }
        accounts={accounts.data
          .filter((a) => a.postable)
          .map((a) => ({ id: a.id, code: a.code, name: a.name }))}
      />
    </>
  );
}

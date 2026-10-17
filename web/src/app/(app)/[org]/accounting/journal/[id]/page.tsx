import { RecordedBy } from "@/features/identity/server";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { JournalDetail } from "@/features/accounting";
import { loadLocationOptions, loadOrgUnitNames } from "@/features/organization/server";
import { canPostJournal, canReadAccounting, loadJournalEntry } from "@/features/accounting/server";

export const metadata: Metadata = { title: "Journal entry" };

export default async function JournalEntryRoute({ params }: PageProps<"/[org]/accounting/journal/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadAccounting(session, organization.id)) {
    return <NoPermission what="viewing the journal" />;
  }

  const [entry, places, orgUnitNames] = await Promise.all([
    attempt(() => loadJournalEntry(organization.id, id)),
    attempt(() => loadLocationOptions(organization.id)),
    loadOrgUnitNames(organization.id),
  ]);
  if (!entry.ok) return <ErrorState error={entry.error} />;
  return (
    <>
      <JournalDetail
        entry={entry.data}
        organizationId={organization.id}
        orgSlug={organization.slug}
        currency={organization.baseCurrency}
        timeZone={organization.timezone}
        canPost={canPostJournal(session, organization.id)}
        tagNames={{
          places: places.ok ? Object.fromEntries(places.data.map((p) => [p.id, p.name])) : {},
          orgUnits: orgUnitNames,
        }}
      />
      <RecordedBy session={session} organizationId={organization.id} userId={entry.data.createdBy} />
    </>
  );
}

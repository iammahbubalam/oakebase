import type { Metadata } from "next";
import { HydrationBoundary } from "@tanstack/react-query";
import { ErrorState } from "@/components/patterns/error-state.client";
import { FilterBar } from "@/components/patterns/filter-bar";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { PartyFilter } from "@/components/patterns/party-filter.client";
import { SearchBox } from "@/components/patterns/search-box.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { AuditList } from "@/features/audit";
import { AUDIT_FILTERS, loadAuditScreen } from "@/features/audit/server";
import { loadUserFilterOptions } from "@/features/identity/server";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Audit log" };

export default async function AuditRoute({ params, searchParams }: PageProps<"/[org]/audit">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  // The audit log is for super administrators; the backend refuses everyone else, this only says so politely.
  if (!session.superAdmin) return <NoPermission what="the audit log" />;

  const filters = parseSearchParams(AUDIT_FILTERS, raw);
  const [state, users] = await Promise.all([
    attempt(() => loadAuditScreen(filters)),
    attempt(() => loadUserFilterOptions(organization.id)),
  ]);
  const actors = users.ok ? users.data : [];

  return (
    <>
      <PageHeader
        title="Audit log"
        description="Who did what, and when. Entries are never edited or deleted."
      />
      <FilterBar>
        <PartyFilter label="Who" param="actorId" value={filters.actorId} options={actors} />
        <SearchBox
          label="Filter by entity type"
          placeholder="Entity type, e.g. Product"
          initial={filters.entityType}
          param="entityType"
        />
        <SearchBox
          label="Filter by entity id"
          placeholder="Entity id"
          initial={filters.entityId}
          param="entityId"
        />
      </FilterBar>
      {state.ok ? (
        <HydrationBoundary state={state.data}>
          <AuditList
            filters={filters}
            timeZone={organization.timezone}
            actorNames={Object.fromEntries(actors.map((a) => [a.id, a.label]))}
          />
        </HydrationBoundary>
      ) : (
        <ErrorState error={state.error} />
      )}
    </>
  );
}

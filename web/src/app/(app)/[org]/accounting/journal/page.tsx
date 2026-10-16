import { PlusIcon } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { HydrationBoundary } from "@tanstack/react-query";
import { DateRangeFilter } from "@/components/patterns/date-range-filter.client";
import { ErrorState } from "@/components/patterns/error-state.client";
import { FilterBar } from "@/components/patterns/filter-bar";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { PlaceFilters } from "@/components/patterns/place-filters";
import {
  loadLocationOptions,
  loadOrgUnitOptions,
  locationFilterOptions,
  orgUnitFilterOptions,
} from "@/features/organization/server";
import { PartyFilter } from "@/components/patterns/party-filter.client";
import { SelectFilter } from "@/components/patterns/select-filter.client";
import { buttonVariants } from "@/components/ui/button";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { JournalList } from "@/features/accounting";
import {
  FILTERABLE_SOURCE_TYPES,
  JOURNAL_FILTERS,
  SOURCE_TYPE_LABELS,
  canPostJournal,
  canReadAccounting,
  loadAccounts,
  loadJournalScreen,
} from "@/features/accounting/server";
import { dateRangeToInstants } from "@/lib/url/filter-fields";
import { orgPath } from "@/lib/url/org-path";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Journal" };

export default async function JournalRoute({ params, searchParams }: PageProps<"/[org]/accounting/journal">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadAccounting(session, organization.id)) {
    return <NoPermission what="viewing the journal" />;
  }

  const urlFilters = parseSearchParams(JOURNAL_FILTERS, raw);
  const filters = dateRangeToInstants(urlFilters, organization.timezone);
  const [state, accounts, placeOptions, unitOptions] = await Promise.all([
    attempt(() => loadJournalScreen(organization.id, filters)),
    attempt(() => loadAccounts(organization.id)),
    attempt(() => loadLocationOptions(organization.id)),
    attempt(() => loadOrgUnitOptions(organization.id)),
  ]);

  return (
    <>
      <PageHeader
        title="Journal"
        description="Every posting to the books, newest first. Entries are never edited or deleted — a mistake is reversed."
        actions={
          canPostJournal(session, organization.id) ? (
            <Link
              href={orgPath(organization.slug, "/accounting/journal/new")}
              className={buttonVariants({ size: "sm" })}
            >
              <PlusIcon data-icon="inline-start" />
              New journal entry
            </Link>
          ) : null
        }
      />
      <FilterBar>
        <SelectFilter
          label="From"
          param="sourceDocType"
          value={urlFilters.sourceDocType}
          allLabel="Everything"
          options={FILTERABLE_SOURCE_TYPES.map((type) => ({
            value: type,
            label: SOURCE_TYPE_LABELS[type] ?? type,
          }))}
        />
        <PartyFilter
          label="Account"
          param="accountId"
          value={urlFilters.accountId}
          options={
            accounts.ok
              ? accounts.data.map((a) => ({ id: a.id, label: `${a.code} — ${a.name}`, keys: [a.code] }))
              : []
          }
        />
        <PlaceFilters
          places={placeOptions.ok ? locationFilterOptions(placeOptions.data) : []}
          orgUnits={unitOptions.ok ? orgUnitFilterOptions(unitOptions.data) : []}
          locationId={urlFilters.locationId}
          orgUnitId={urlFilters.orgUnitId}
        />
        <DateRangeFilter from={urlFilters.from} to={urlFilters.to} />
      </FilterBar>
      {state.ok ? (
        <HydrationBoundary state={state.data}>
          <JournalList
            organizationId={organization.id}
            orgSlug={organization.slug}
            filters={filters}
            currency={organization.baseCurrency}
            timeZone={organization.timezone}
          />
        </HydrationBoundary>
      ) : (
        <ErrorState error={state.error} />
      )}
    </>
  );
}

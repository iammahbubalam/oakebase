import type { Metadata } from "next";
import { DateFilter } from "@/components/patterns/date-filter.client";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { FilterBar } from "@/components/patterns/filter-bar";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { SelectFilter } from "@/components/patterns/select-filter.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { todayDateString } from "@/domain/datetime";
import { TrialBalanceTable } from "@/features/accounting";
import {
  TRIAL_BALANCE_FILTERS,
  canReadAccounting,
  loadFiscalYears,
  loadTrialBalance,
} from "@/features/accounting/server";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Trial balance" };

export default async function TrialBalanceRoute({
  params,
  searchParams,
}: PageProps<"/[org]/accounting/trial-balance">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadAccounting(session, organization.id)) {
    return <NoPermission what="viewing the trial balance" />;
  }

  const filters = parseSearchParams(TRIAL_BALANCE_FILTERS, raw);
  const years = await attempt(() => loadFiscalYears(organization.id));
  if (!years.ok) {
    return (
      <>
        <PageHeader title="Trial balance" />
        <ErrorState error={years.error} />
      </>
    );
  }
  if (years.data.length === 0) {
    return (
      <>
        <PageHeader title="Trial balance" />
        <EmptyState title="No fiscal year yet">
          Create a fiscal year first; the trial balance is per year.
        </EmptyState>
      </>
    );
  }
  // The year asked for; else the one that contains today; else the latest.
  const today = todayDateString(organization.timezone);
  const year =
    years.data.find((y) => y.id === filters.fiscalYearId) ??
    years.data.find((y) => y.startsOn <= today && today <= y.endsOn) ??
    years.data[0]!;
  const rows = await attempt(() =>
    loadTrialBalance(organization.id, year.id, filters.asOf, organization.timezone),
  );

  return (
    <>
      <PageHeader
        title="Trial balance"
        description="What each account has taken on each side in the fiscal year, and whether the books agree."
      />
      <FilterBar>
        <SelectFilter
          label="Fiscal year"
          param="fiscalYearId"
          value={year.id}
          required
          options={years.data.map((y) => ({ value: y.id, label: y.label }))}
        />
        <DateFilter label="Up to (optional)" param="asOf" value={filters.asOf} />
      </FilterBar>
      {rows.ok ? (
        <TrialBalanceTable
          rows={rows.data}
          orgSlug={organization.slug}
          currency={organization.baseCurrency}
        />
      ) : (
        <ErrorState error={rows.error} />
      )}
    </>
  );
}

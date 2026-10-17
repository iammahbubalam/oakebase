import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { HydrationBoundary } from "@tanstack/react-query";
import { DateFilter } from "@/components/patterns/date-filter.client";
import { ErrorState } from "@/components/patterns/error-state.client";
import { FilterBar } from "@/components/patterns/filter-bar";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { endOfDayInstant, formatCalendarDate } from "@/domain/datetime";
import { AccountDetail, JournalList } from "@/features/accounting";
import {
  canReadAccounting,
  loadAccount,
  loadAccountBalance,
  loadAccounts,
  loadJournalScreen,
  naturalBalance,
} from "@/features/accounting/server";
import { dateParam } from "@/lib/url/filter-fields";
import { isUuid } from "@/lib/url/ids";
import { orgPath } from "@/lib/url/org-path";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Account" };

export default async function AccountRoute({
  params,
  searchParams,
}: PageProps<"/[org]/accounting/accounts/[id]">) {
  const [{ org, id }, raw] = await Promise.all([params, searchParams]);
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadAccounting(session, organization.id)) {
    return <NoPermission what="viewing accounts" />;
  }

  const { asOf } = parseSearchParams({ asOf: dateParam() }, raw);
  // A chosen day is the whole day: up to its last moment in the organization's own time. No day = everything up to now.
  const cutoff = asOf ? endOfDayInstant(asOf, organization.timezone) : undefined;
  const account = await attempt(() => loadAccount(organization.id, id));
  if (!account.ok) return <ErrorState error={account.error} />;

  const filters = { accountId: id, ...(cutoff ? { to: cutoff } : {}) };
  const [balance, chart, state] = await Promise.all([
    attempt(() => loadAccountBalance(id, cutoff)),
    attempt(() => loadAccounts(organization.id)),
    attempt(() => loadJournalScreen(organization.id, filters)),
  ]);
  const parent = account.data.parentId
    ? chart.ok
      ? chart.data.find((a) => a.id === account.data.parentId)
      : undefined
    : undefined;

  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(organization.slug, "/accounting")} className="hover:underline">
          Accounting
        </Link>
        <span aria-hidden> / </span>
        <Link href={orgPath(organization.slug, "/accounting/accounts")} className="hover:underline">
          Chart of accounts
        </Link>
        <span aria-hidden> / </span>
        {account.data.code}
      </nav>
      <PageHeader title={`${account.data.code} — ${account.data.name}`} />
      <FilterBar>
        <DateFilter label="As of" param="asOf" value={asOf} />
      </FilterBar>
      {balance.ok ? (
        <AccountDetail
          orgSlug={organization.slug}
          account={account.data}
          balance={naturalBalance(balance.data.balance, account.data.normalBalance)}
          asOfLabel={asOf ? `as of ${formatCalendarDate(asOf)}` : "now"}
          currency={organization.baseCurrency}
          parent={parent ? { id: parent.id, code: parent.code, name: parent.name } : null}
        />
      ) : (
        <ErrorState error={balance.error} />
      )}
      <section aria-labelledby="acct-entries" className="mt-8 space-y-3">
        <h2 id="acct-entries" className="text-base font-semibold">
          Entries on this account
        </h2>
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
      </section>
    </>
  );
}

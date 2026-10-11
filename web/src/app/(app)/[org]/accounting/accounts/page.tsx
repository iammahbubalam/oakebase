import type { Metadata } from "next";
import { FilterBar } from "@/components/patterns/filter-bar";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { SelectFilter } from "@/components/patterns/select-filter.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { AccountsPage } from "@/features/accounting";
import {
  ACCOUNT_FILTERS,
  canManageAccounts,
  canReadAccounting,
  loadAccounts,
} from "@/features/accounting/server";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Chart of accounts" };

export default async function AccountsRoute({
  params,
  searchParams,
}: PageProps<"/[org]/accounting/accounts">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadAccounting(session, organization.id)) {
    return <NoPermission what="viewing the chart of accounts" />;
  }

  const { status } = parseSearchParams(ACCOUNT_FILTERS, raw);
  // The list may be narrowed by status; the forms always need the whole chart (parents, roles already taken).
  const [accounts, chart] = await Promise.all([
    attempt(() => loadAccounts(organization.id, status)),
    status ? attempt(() => loadAccounts(organization.id)) : Promise.resolve(null),
  ]);
  if (!accounts.ok) {
    return (
      <>
        <PageHeader title="Chart of accounts" />
        <ErrorState error={accounts.error} />
      </>
    );
  }
  const whole = chart ? (chart.ok ? chart.data : accounts.data) : accounts.data;

  return (
    <AccountsPage
      organizationId={organization.id}
      orgSlug={organization.slug}
      accounts={accounts.data}
      chart={whole}
      canManage={canManageAccounts(session, organization.id)}
      filters={
        <FilterBar>
          <SelectFilter
            label="Status"
            param="status"
            value={status}
            options={[
              { value: "ACTIVE", label: "Active" },
              { value: "ARCHIVED", label: "Archived" },
            ]}
          />
        </FilterBar>
      }
    />
  );
}

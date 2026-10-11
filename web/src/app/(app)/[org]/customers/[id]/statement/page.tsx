import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import Link from "next/link";
import { DateRangeFilter } from "@/components/patterns/date-range-filter.client";
import { ErrorState } from "@/components/patterns/error-state.client";
import { FilterBar } from "@/components/patterns/filter-bar";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { loadCustomer } from "@/features/customer/server";
import { CustomerStatement } from "@/features/sales";
import {
  CUSTOMER_STATEMENT_FILTERS,
  canReadSalesFinance,
  loadCustomerStatement,
} from "@/features/sales/server";
import { dateRangeToInstants } from "@/lib/url/filter-fields";
import { orgPath } from "@/lib/url/org-path";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Customer Statement" };

export default async function CustomerStatementRoute({
  params,
  searchParams,
}: PageProps<"/[org]/customers/[id]/statement">) {
  const [{ org, id }, raw] = await Promise.all([params, searchParams]);
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSalesFinance(session, organization.id)) {
    return <NoPermission what="viewing customer statements" />;
  }

  const urlFilters = parseSearchParams(CUSTOMER_STATEMENT_FILTERS, raw);
  const [customer, statement] = await Promise.all([
    attempt(() => loadCustomer(organization.id, id)),
    attempt(() =>
      loadCustomerStatement(organization.id, id, dateRangeToInstants(urlFilters, organization.timezone)),
    ),
  ]);
  if (!customer.ok) return <ErrorState error={customer.error} />;

  return (
    <div className="space-y-6">
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(organization.slug, "/customers")} className="hover:underline">
          Customers
        </Link>
        <span aria-hidden> / </span>
        <Link href={orgPath(organization.slug, `/customers/${customer.data.id}`)} className="hover:underline">
          {customer.data.name}
        </Link>
        <span aria-hidden> / </span>
        <span>Statement</span>
      </nav>

      <PageHeader
        title={`Statement: ${customer.data.name}`}
        description={`Invoices and receipts of customer ${customer.data.code}, oldest first.`}
      />

      <FilterBar>
        <DateRangeFilter from={urlFilters.from} to={urlFilters.to} />
      </FilterBar>

      {statement.ok ? (
        <CustomerStatement
          lines={statement.data}
          orgSlug={organization.slug}
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
        />
      ) : (
        <ErrorState error={statement.error} />
      )}
    </div>
  );
}

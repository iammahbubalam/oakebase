import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import Link from "next/link";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { StatementFiltersForm, SupplierStatementTable } from "@/features/purchasing";
import {
  STATEMENT_FILTERS,
  canReadPurchasingFinance,
  loadSupplierStatement,
} from "@/features/purchasing/server";
import { loadSupplier } from "@/features/supplier/server";
import { dateRangeToInstants } from "@/lib/url/filter-fields";
import { orgPath } from "@/lib/url/org-path";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Supplier Statement" };

export default async function SupplierStatementRoute({
  params,
  searchParams,
}: PageProps<"/[org]/suppliers/[id]/statement">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const raw = await searchParams;

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasingFinance(session, organization.id)) {
    return <NoPermission what="viewing supplier statements" />;
  }

  const urlFilters = parseSearchParams(STATEMENT_FILTERS, raw);
  const [supplier, statement] = await Promise.all([
    attempt(() => loadSupplier(organization.id, id)),
    attempt(() =>
      loadSupplierStatement(organization.id, id, dateRangeToInstants(urlFilters, organization.timezone)),
    ),
  ]);

  if (!supplier.ok) return <ErrorState error={supplier.error} />;

  return (
    <div className="space-y-6">
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(organization.slug, "/suppliers")} className="hover:underline">
          Suppliers
        </Link>
        <span aria-hidden> / </span>
        <Link href={orgPath(organization.slug, `/suppliers/${supplier.data.id}`)} className="hover:underline">
          {supplier.data.name}
        </Link>
        <span aria-hidden> / </span>
        <span>Statement</span>
      </nav>

      <PageHeader
        title={`Statement: ${supplier.data.name}`}
        description={`Transaction ledger and running AP balance for supplier ${supplier.data.code}.`}
      />

      <StatementFiltersForm urlFilters={urlFilters} />

      {statement.ok ? (
        <SupplierStatementTable
          orgSlug={organization.slug}
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
          lines={statement.data}
        />
      ) : (
        <ErrorState error={statement.error} />
      )}
    </div>
  );
}

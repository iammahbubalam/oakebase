import type { Metadata } from "next";
import Link from "next/link";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SupplierStatementTable } from "@/features/purchasing";
import { canReadPurchasingFinance, loadSupplierStatement } from "@/features/purchasing/server";
import { loadSupplier } from "@/features/supplier/server";
import { orgPath } from "@/lib/url/org-path";

export const metadata: Metadata = { title: "Supplier Statement" };

export default async function SupplierStatementRoute({
  params,
  searchParams,
}: PageProps<"/[org]/suppliers/[id]/statement">) {
  const { org, id } = await params;
  const { from, to } = await searchParams;

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasingFinance(session, organization.id)) {
    return <NoPermission what="viewing supplier statements" />;
  }

  const [supplier, statement] = await Promise.all([
    attempt(() => loadSupplier(organization.id, id)),
    attempt(() =>
      loadSupplierStatement(organization.id, id, {
        from: typeof from === "string" ? from : undefined,
        to: typeof to === "string" ? to : undefined,
      }),
    ),
  ]);

  if (!supplier.ok) return <ErrorState error={supplier.error} />;
  if (!statement.ok) return <ErrorState error={statement.error} />;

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

      <SupplierStatementTable
        orgSlug={organization.slug}
        currency={organization.baseCurrency}
        timeZone={organization.timezone}
        lines={statement.data}
      />
    </div>
  );
}

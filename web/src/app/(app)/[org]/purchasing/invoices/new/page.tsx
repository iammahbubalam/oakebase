import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { serverApi, unwrap } from "@/data/api/server";
import { loadWorkspace } from "@/data/session/workspace";
import { loadBranches } from "@/features/organization/server";
import { SupplierInvoiceForm } from "@/features/purchasing";
import { canInvoicePurchasing } from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Record Supplier Invoice" };

export default async function NewSupplierInvoiceRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/invoices/new">) {
  const { org } = await params;
  const { supplierId, branchId } = await searchParams;

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canInvoicePurchasing(session, organization.id)) {
    return <NoPermission what="recording supplier invoices" />;
  }

  const [branches, suppliersPage] = await Promise.all([
    loadBranches(organization.id),
    unwrap(
      serverApi.GET("/api/v1/suppliers", {
        params: { query: { organizationId: organization.id, limit: 100 } },
      }),
    ),
  ]);

  const suppliers = suppliersPage.items.map((s) => ({
    id: s.id,
    name: s.name,
  }));

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <SupplierInvoiceForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        branches={branches}
        suppliers={suppliers}
        defaultBranchId={typeof branchId === "string" ? branchId : undefined}
        defaultSupplierId={typeof supplierId === "string" ? supplierId : undefined}
      />
    </div>
  );
}

import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { serverApi, unwrap } from "@/data/api/server";
import { loadWorkspace } from "@/data/session/workspace";
import { loadBranches } from "@/features/organization/server";
import { SupplierPaymentForm } from "@/features/purchasing";
import { canPayPurchasing } from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Record Supplier Payment" };

export default async function NewSupplierPaymentRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/payments/new">) {
  const { org } = await params;
  const { supplierId, branchId, documentId, documentType, amount } = await searchParams;

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canPayPurchasing(session, organization.id)) {
    return <NoPermission what="recording supplier payments" />;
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

  const docType = documentType === "DIRECT_PURCHASE" ? "DIRECT_PURCHASE" : "SUPPLIER_INVOICE";

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <SupplierPaymentForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        branches={branches}
        suppliers={suppliers}
        defaultBranchId={typeof branchId === "string" ? branchId : undefined}
        defaultSupplierId={typeof supplierId === "string" ? supplierId : undefined}
        defaultPaidDocumentType={docType}
        defaultPaidDocumentId={typeof documentId === "string" ? documentId : undefined}
        defaultAmount={typeof amount === "string" ? amount : undefined}
      />
    </div>
  );
}

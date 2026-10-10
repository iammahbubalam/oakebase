import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SupplierPaymentForm } from "@/features/purchasing";
import { canPayPurchasing, loadPaymentReferences } from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Record Supplier Payment" };

export default async function NewSupplierPaymentRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/payments/new">) {
  const [{ org }, query] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canPayPurchasing(session, organization.id)) {
    return <NoPermission what="recording supplier payments" />;
  }

  const references = await attempt(() => loadPaymentReferences(organization.id));
  if (!references.ok) return <ErrorState error={references.error} />;
  const pick = (value: string | string[] | undefined) => (typeof value === "string" ? value : undefined);

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <SupplierPaymentForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        branches={references.data.branches}
        suppliers={references.data.suppliers}
        defaultBranchId={pick(query.branchId)}
        defaultSupplierId={pick(query.supplierId)}
        defaultPaidDocumentType={
          query.documentType === "DIRECT_PURCHASE" ? "DIRECT_PURCHASE" : "SUPPLIER_INVOICE"
        }
        defaultPaidDocumentId={pick(query.documentId)}
        defaultAmount={pick(query.amount)}
      />
    </div>
  );
}

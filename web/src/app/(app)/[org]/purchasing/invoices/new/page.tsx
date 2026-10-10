import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SupplierInvoiceForm } from "@/features/purchasing";
import { canInvoicePurchasing, loadInvoiceReferences } from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Record Supplier Invoice" };

export default async function NewSupplierInvoiceRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/invoices/new">) {
  const [{ org }, query] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canInvoicePurchasing(session, organization.id)) {
    return <NoPermission what="recording supplier invoices" />;
  }

  const references = await attempt(() => loadInvoiceReferences(organization.id));
  if (!references.ok) return <ErrorState error={references.error} />;
  const pick = (value: string | string[] | undefined) => (typeof value === "string" ? value : undefined);

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <SupplierInvoiceForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        branches={references.data.branches}
        suppliers={references.data.suppliers}
        defaultBranchId={pick(query.branchId)}
        defaultSupplierId={pick(query.supplierId)}
      />
    </div>
  );
}

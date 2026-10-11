import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { PurchaseOrderForm } from "@/features/purchasing";
import { canManagePurchasing, loadPurchaseOrderReferences } from "@/features/purchasing/server";

export const metadata: Metadata = { title: "New purchase order" };

export default async function NewPurchaseOrderRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/orders/new">) {
  const [{ org }, query] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canManagePurchasing(session, organization.id)) {
    return <NoPermission what="creating purchase orders" />;
  }

  const references = await attempt(() => loadPurchaseOrderReferences(organization.id));
  if (!references.ok) {
    return (
      <>
        <PageHeader title="New purchase order" />
        <ErrorState error={references.error} />
      </>
    );
  }
  const { branches, suppliers, products, units } = references.data;

  return (
    <>
      <PageHeader
        title="New purchase order"
        description="Saved as a draft. Approve it on the next page to start receiving goods."
      />
      <PurchaseOrderForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        currency={organization.baseCurrency}
        branches={branches}
        suppliers={suppliers}
        products={products}
        units={units}
        defaultSupplierId={typeof query.supplierId === "string" ? query.supplierId : undefined}
      />
    </>
  );
}

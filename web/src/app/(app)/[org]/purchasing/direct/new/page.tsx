import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { DirectPurchaseForm } from "@/features/purchasing";
import {
  canDirectPurchase,
  canDirectPurchaseAt,
  loadDirectPurchaseReferences,
} from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Record Direct Purchase" };

export default async function NewDirectPurchaseRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/direct/new">) {
  const [{ org }, query] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canDirectPurchase(session, organization.id)) {
    return <NoPermission what="recording direct purchases" />;
  }

  const references = await attempt(() => loadDirectPurchaseReferences(organization.id));
  if (!references.ok) return <ErrorState error={references.error} />;
  const { branches, warehouses, suppliers, products, units } = references.data;
  const pick = (value: string | string[] | undefined) => (typeof value === "string" ? value : undefined);

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <PageHeader
        title="Record direct purchase"
        description="Goods bought and received at once, without a purchase order."
      />
      <DirectPurchaseForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        currency={organization.baseCurrency}
        branches={branches}
        // Only the warehouses this user may buy into (DIRECT_PURCHASE is a warehouse-scope permission).
        warehouses={warehouses.filter((w) => canDirectPurchaseAt(session, organization.id, w.id))}
        suppliers={suppliers}
        products={products}
        units={units}
        defaultBranchId={pick(query.branchId)}
        defaultWarehouseId={pick(query.warehouseId)}
        defaultSupplierId={pick(query.supplierId)}
      />
    </div>
  );
}

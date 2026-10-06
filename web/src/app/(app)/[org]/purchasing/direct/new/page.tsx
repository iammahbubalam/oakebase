import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { serverApi, unwrap } from "@/data/api/server";
import { loadWorkspace } from "@/data/session/workspace";
import { loadBranches, loadWarehouses } from "@/features/organization/server";
import { DirectPurchaseForm } from "@/features/purchasing";
import { canDirectPurchase } from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Record Direct Purchase" };

export default async function NewDirectPurchaseRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/direct/new">) {
  const { org } = await params;
  const { supplierId, branchId, warehouseId } = await searchParams;

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canDirectPurchase(session, organization.id)) {
    return <NoPermission what="recording direct purchases" />;
  }

  const [branches, warehouses, suppliersPage, productsPage, uomsPage] = await Promise.all([
    loadBranches(organization.id),
    loadWarehouses(organization.id),
    unwrap(
      serverApi.GET("/api/v1/suppliers", {
        params: { query: { organizationId: organization.id, limit: 100 } },
      }),
    ),
    unwrap(
      serverApi.GET("/api/v1/products", {
        params: { query: { organizationId: organization.id, limit: 200 } },
      }),
    ),
    unwrap(
      serverApi.GET("/api/v1/uoms", {
        params: { query: { limit: 100 } },
      }),
    ),
  ]);

  const uomMap = Object.fromEntries(uomsPage.items.map((u) => [u.id, u.code]));

  const suppliers = suppliersPage.items.map((s) => ({
    id: s.id,
    name: s.name,
  }));

  const products = productsPage.items
    .filter((p) => p.status === "ACTIVE")
    .map((p) => ({
      id: p.id,
      name: p.name,
      unit: uomMap[p.baseUomId] ?? "—",
      baseUomId: p.baseUomId,
      batchTracked: p.batchTracked,
    }));

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <DirectPurchaseForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        branches={branches}
        warehouses={warehouses}
        suppliers={suppliers}
        products={products}
        defaultBranchId={typeof branchId === "string" ? branchId : undefined}
        defaultWarehouseId={typeof warehouseId === "string" ? warehouseId : undefined}
        defaultSupplierId={typeof supplierId === "string" ? supplierId : undefined}
      />
    </div>
  );
}

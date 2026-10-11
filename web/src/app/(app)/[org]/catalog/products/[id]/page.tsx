import { PencilIcon } from "lucide-react";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import Link from "next/link";
import { ErrorState } from "@/components/patterns/error-state.client";
import { buttonVariants } from "@/components/ui/button";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { ProductConversions, ProductDetail, ProductPrice, ProductStatusButton } from "@/features/catalog";
import {
  canManagePrice,
  canManageProducts,
  canReadPrice,
  loadProductDetail,
} from "@/features/catalog/server";
import { ProductBatches } from "@/features/inventory";
import { canManageBatches, canReadBatches, loadBatchesScreen } from "@/features/inventory/server";
import { orgPath } from "@/lib/url/org-path";

export const metadata: Metadata = { title: "Product" };

// Thin on purpose (rule B4): read params, call the area's loader, render its components.
export default async function ProductRoute({ params }: PageProps<"/[org]/catalog/products/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;
  const mayManage = canManageProducts(session, organization.id);
  const mayReadPrice = canReadPrice(session, organization.id);
  const mayReadInventory = canReadBatches(session, organization.id);

  const [loaded, batchesState] = await Promise.all([
    attempt(() => loadProductDetail(organization.id, id, { withPrice: mayReadPrice })),
    attempt(async () => {
      if (!mayReadInventory) return null;
      return loadBatchesScreen(organization.id, id);
    }),
  ]);

  if (!loaded.ok) return <ErrorState error={loaded.error} />;
  const { product, conversions, price, units, baseUomId } = loaded.data;
  const archived = product.status === "ARCHIVED";

  // Buttons for what the user may do; the backend still decides (rule F3). Archived products
  // cannot be modified (COMMON.ARCHIVED), so only Activate is offered.
  const actions = mayManage ? (
    <div className="flex gap-2">
      {!archived && (
        <Link
          href={orgPath(organization.slug, `/catalog/products/${product.id}/edit`)}
          className={buttonVariants({ size: "sm" })}
        >
          <PencilIcon data-icon="inline-start" />
          Edit
        </Link>
      )}
      <ProductStatusButton
        organizationId={organization.id}
        product={{ id: product.id, code: product.code, name: product.name, archived }}
      />
    </div>
  ) : null;

  return (
    <ProductDetail product={product} orgSlug={organization.slug} actions={actions}>
      <ProductConversions
        productId={product.id}
        baseUnit={product.unit}
        conversions={conversions}
        units={units}
        baseUomId={baseUomId}
        canManage={mayManage && !archived}
      />
      {mayReadPrice && (
        <ProductPrice
          organizationId={organization.id}
          productId={product.id}
          price={price}
          currency={organization.baseCurrency}
          canManage={canManagePrice(session, organization.id) && !archived}
        />
      )}
      {product.batchTracked && mayReadInventory && batchesState.ok && batchesState.data && (
        <ProductBatches
          organizationId={organization.id}
          productId={product.id}
          state={batchesState.data}
          canAdjust={canManageBatches(session, organization.id) && !archived}
        />
      )}
    </ProductDetail>
  );
}

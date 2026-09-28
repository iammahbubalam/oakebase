import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { ProductsPage } from "@/features/catalog";
import { PRODUCT_FILTERS, canManageProducts, loadProductsScreen } from "@/features/catalog/server";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Products" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function ProductsRoute({ params, searchParams }: PageProps<"/[org]/catalog/products">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  const filters = parseSearchParams(PRODUCT_FILTERS, raw);
  const screen = await attempt(() => loadProductsScreen(organization.id, filters));
  if (!screen.ok) {
    return (
      <>
        <PageHeader title="Products" />
        <ErrorState error={screen.error} />
      </>
    );
  }
  return (
    <ProductsPage
      organizationId={organization.id}
      orgSlug={organization.slug}
      filters={filters}
      lookups={screen.data.lookups}
      state={screen.data.state}
      canManage={canManageProducts(session, organization.id)}
    />
  );
}

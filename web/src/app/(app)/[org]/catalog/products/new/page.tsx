import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { ErrorState } from "@/components/patterns/error-state.client";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { ProductForm, productFormDefaults } from "@/features/catalog";
import { canManageProducts, loadProductFormOptions } from "@/features/catalog/server";

export const metadata: Metadata = { title: "New product" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function NewProductRoute({ params }: PageProps<"/[org]/catalog/products/new">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;
  if (!canManageProducts(session, organization.id)) return <NoPermission what="creating products" />;

  const options = await attempt(() => loadProductFormOptions(organization.id));
  if (!options.ok) return <ErrorState error={options.error} />;
  return (
    <>
      <PageHeader title="New product" description="Code and base unit are fixed once saved." />
      <ProductForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        options={options.data}
        defaults={productFormDefaults()}
      />
    </>
  );
}

import type { Metadata } from "next";
import { isUuid } from "@/lib/url/ids";
import { redirect, notFound } from "next/navigation";
import { NoPermission } from "@/components/patterns/no-permission";
import { ErrorState } from "@/components/patterns/error-state.client";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { ProductForm, productFormDefaults } from "@/features/catalog";
import { canManageProducts, loadProductForEdit } from "@/features/catalog/server";
import { orgPath } from "@/lib/url/org-path";

export const metadata: Metadata = { title: "Edit product" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function EditProductRoute({ params }: PageProps<"/[org]/catalog/products/[id]/edit">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;
  if (!canManageProducts(session, organization.id)) return <NoPermission what="editing products" />;

  const loaded = await attempt(() => loadProductForEdit(organization.id, id));
  if (!loaded.ok) return <ErrorState error={loaded.error} />;
  const { view, options } = loaded.data;
  // An archived product cannot be modified (COMMON.ARCHIVED): back to its page, which offers Activate.
  if (view.status === "ARCHIVED") redirect(orgPath(organization.slug, `/catalog/products/${view.id}`));
  return (
    <>
      <PageHeader title={`Edit ${view.name}`} />
      <ProductForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        options={options}
        defaults={productFormDefaults(view)}
        product={{
          id: view.id,
          code: view.code,
          version: view.version,
          parentProductId: view.parentProductId,
          attributes: view.attributes,
        }}
      />
    </>
  );
}

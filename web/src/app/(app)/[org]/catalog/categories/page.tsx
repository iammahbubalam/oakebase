import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { CategoriesPage } from "@/features/catalog";
import { canManageCategories, loadCategoriesScreen } from "@/features/catalog/server";

export const metadata: Metadata = { title: "Categories" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function CategoriesRoute({ params }: PageProps<"/[org]/catalog/categories">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  const state = await attempt(() => loadCategoriesScreen(organization.id));
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Categories" />
        <ErrorState error={state.error} />
      </>
    );
  }
  return (
    <CategoriesPage
      organizationId={organization.id}
      orgSlug={organization.slug}
      state={state.data}
      canManage={canManageCategories(session, organization.id)}
    />
  );
}

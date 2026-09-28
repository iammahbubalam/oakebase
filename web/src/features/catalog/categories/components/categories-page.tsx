import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { orgPath } from "@/lib/url/org-path";
import { CategoriesTable } from "./categories-table.client";
import { NewCategoryButton } from "./category-actions.client";

/** The categories screen (W-039): header, first page from the server, create/edit in dialogs. */
export function CategoriesPage({
  organizationId,
  orgSlug,
  state,
  canManage,
}: {
  organizationId: string;
  orgSlug: string;
  state: DehydratedState;
  canManage: boolean;
}) {
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/catalog")} className="hover:underline">
          Catalog setup
        </Link>
        <span aria-hidden> / </span>Categories
      </nav>
      <PageHeader
        title="Categories"
        description="Groups for products in this organization."
        actions={canManage ? <NewCategoryButton organizationId={organizationId} /> : null}
      />
      <HydrationBoundary state={state}>
        <CategoriesTable organizationId={organizationId} canManage={canManage} />
      </HydrationBoundary>
    </>
  );
}

import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { orgPath } from "@/lib/url/org-path";
import { NewUnitButton } from "./unit-actions.client";
import { UnitsTable } from "./units-table.client";

/** Units of measure (W-038): shared by every organization; create and rename in dialogs. */
export function UnitsPage({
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
        <span aria-hidden> / </span>Units of measure
      </nav>
      <PageHeader
        title="Units of measure"
        description="How products are counted. Shared by every organization in this installation."
        actions={canManage ? <NewUnitButton organizationId={organizationId} /> : null}
      />
      <HydrationBoundary state={state}>
        <UnitsTable organizationId={organizationId} canManage={canManage} />
      </HydrationBoundary>
    </>
  );
}

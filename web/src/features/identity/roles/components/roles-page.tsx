import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import { PlusIcon } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { buttonVariants } from "@/components/ui/button";
import { orgPath } from "@/lib/url/org-path";
import { RolesTable } from "./roles-table.client";

export function RolesPage({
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
        <Link href={orgPath(orgSlug, "/users")} className="hover:underline">
          Users & roles
        </Link>
        <span aria-hidden> / </span>
        <span>Roles</span>
      </nav>
      <PageHeader
        title="Roles"
        description="Permission sets that can be granted to users over the whole organization, an org unit or a location."
        actions={
          canManage ? (
            <Link href={orgPath(orgSlug, "/users/roles/new")} className={buttonVariants({ size: "sm" })}>
              <PlusIcon data-icon="inline-start" />
              New role
            </Link>
          ) : null
        }
      />
      <HydrationBoundary state={state}>
        <RolesTable organizationId={organizationId} orgSlug={orgSlug} />
      </HydrationBoundary>
    </>
  );
}

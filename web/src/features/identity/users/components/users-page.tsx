import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import { PlusIcon } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { SearchBox } from "@/components/patterns/search-box.client";
import { buttonVariants } from "@/components/ui/button";
import { orgPath } from "@/lib/url/org-path";
import type { UserFilters } from "../schemas";
import { UsersTable } from "./users-table.client";

export function UsersPage({
  organizationId,
  orgSlug,
  timeZone,
  state,
  filters,
  canManage,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string;
  state: DehydratedState;
  filters: UserFilters;
  canManage: boolean;
}) {
  return (
    <>
      <PageHeader
        title="Users & roles"
        actions={
          <div className="flex items-center gap-2">
            <Link
              href={orgPath(orgSlug, "/users/roles")}
              className={buttonVariants({ size: "sm", variant: "outline" })}
            >
              Roles
            </Link>
            {canManage && (
              <Link href={orgPath(orgSlug, "/users/new")} className={buttonVariants({ size: "sm" })}>
                <PlusIcon data-icon="inline-start" />
                New user
              </Link>
            )}
          </div>
        }
      />
      <div className="mb-4">
        <SearchBox
          label="Search users by username or name"
          placeholder="Search username or name"
          initial={filters.q}
        />
      </div>
      <HydrationBoundary state={state}>
        <UsersTable organizationId={organizationId} orgSlug={orgSlug} timeZone={timeZone} filters={filters} />
      </HydrationBoundary>
    </>
  );
}

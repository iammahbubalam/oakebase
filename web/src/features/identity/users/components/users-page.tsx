import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import { PlusIcon } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { buttonVariants } from "@/components/ui/button";
import { orgPath } from "@/lib/url/org-path";
import { UsersTable } from "./users-table.client";

export function UsersPage({
  organizationId,
  orgSlug,
  timeZone,
  state,
  canManage,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string;
  state: DehydratedState;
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
      <HydrationBoundary state={state}>
        <UsersTable organizationId={organizationId} orgSlug={orgSlug} timeZone={timeZone} />
      </HydrationBoundary>
    </>
  );
}

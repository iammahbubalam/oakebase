import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { RoleDetail } from "@/features/identity";
import { canManageRoles, canReadRoles, loadRole } from "@/features/identity/server";

export const metadata: Metadata = { title: "Role" };

export default async function RoleDetailRoute({ params }: PageProps<"/[org]/users/roles/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadRoles(session, organization.id)) {
    return (
      <ErrorState
        error={{ code: "IDENTITY.ROLE_NOT_FOUND", message: "Role not found, or not available to you." }}
      />
    );
  }

  const role = await attempt(() => loadRole(organization.id, id));
  if (!role.ok) return <ErrorState error={role.error} />;

  return (
    <RoleDetail
      role={role.data}
      organizationId={organization.id}
      orgSlug={organization.slug}
      canManage={canManageRoles(session, organization.id)}
    />
  );
}

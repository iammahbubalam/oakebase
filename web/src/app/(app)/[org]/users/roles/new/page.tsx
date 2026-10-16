import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { RoleForm } from "@/features/identity";
import { canManageRoles, grantablePermissions } from "@/features/identity/server";

export const metadata: Metadata = { title: "New role" };

export default async function NewRoleRoute({ params }: PageProps<"/[org]/users/roles/new">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canManageRoles(session, organization.id)) {
    return <NoPermission what="creating roles" />;
  }

  return (
    <RoleForm
      organizationId={organization.id}
      orgSlug={organization.slug}
      grantable={grantablePermissions(session, organization.id)}
    />
  );
}

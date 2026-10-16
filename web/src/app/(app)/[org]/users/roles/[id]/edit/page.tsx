import type { Metadata } from "next";
import { isUuid } from "@/lib/url/ids";
import { redirect, notFound } from "next/navigation";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { RoleForm } from "@/features/identity";
import { canManageRoles, grantablePermissions, loadRole } from "@/features/identity/server";
import { orgPath } from "@/lib/url/org-path";

export const metadata: Metadata = { title: "Edit role" };

export default async function EditRoleRoute({ params }: PageProps<"/[org]/users/roles/[id]/edit">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canManageRoles(session, organization.id)) {
    return <NoPermission what="editing roles" />;
  }

  const loaded = await attempt(() => loadRole(organization.id, id));
  if (!loaded.ok) return <ErrorState error={loaded.error} />;
  const role = loaded.data;

  // System roles and archived roles cannot be edited
  if (role.systemRole || role.status === "ARCHIVED") {
    redirect(orgPath(organization.slug, `/users/roles/${role.id}`));
  }

  return (
    <RoleForm
      organizationId={organization.id}
      orgSlug={organization.slug}
      initial={role}
      grantable={grantablePermissions(session, organization.id)}
    />
  );
}

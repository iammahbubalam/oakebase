import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { RolesPage } from "@/features/identity";
import { canManageRoles, canReadRoles, loadRolesScreen } from "@/features/identity/server";

export const metadata: Metadata = { title: "Roles" };

export default async function RolesRoute({ params }: PageProps<"/[org]/users/roles">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadRoles(session, organization.id)) return <NoPermission what="viewing roles" />;

  const state = await loadRolesScreen(organization.id);

  return (
    <RolesPage
      organizationId={organization.id}
      orgSlug={organization.slug}
      state={state}
      canManage={canManageRoles(session, organization.id)}
    />
  );
}

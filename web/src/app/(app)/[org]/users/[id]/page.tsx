import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { UserDetail } from "@/features/identity";
import { canManageUsers, canReadUsers, canRevokeUserSessions, loadUser } from "@/features/identity/server";

export const metadata: Metadata = { title: "User" };

export default async function UserRoute({ params }: PageProps<"/[org]/users/[id]">) {
  const { org, id } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadUsers(session, organization.id)) return <NoPermission what="viewing users" />;

  const user = await attempt(() => loadUser(organization.id, id));
  if (!user.ok) return <ErrorState error={user.error} />;

  return (
    <UserDetail
      user={user.data}
      organizationId={organization.id}
      orgSlug={organization.slug}
      timeZone={organization.timezone}
      canManage={canManageUsers(session, organization.id)}
      canRevoke={canRevokeUserSessions(session, organization.id)}
    />
  );
}

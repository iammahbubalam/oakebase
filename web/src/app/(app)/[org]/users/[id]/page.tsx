import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { UserDetail } from "@/features/identity";
import {
  canAssignRoles,
  canManageUsers,
  canReadUsers,
  canRevokeUserSessions,
  loadActiveRoles,
  loadUser,
  loadUserAssignments,
} from "@/features/identity/server";
import { loadLocationOptions, loadOrgUnitOptions, selectableLocations } from "@/features/organization/server";

export const metadata: Metadata = { title: "User" };

const toChoice = (o: { id: string; label: string; depth: number }) => ({
  id: o.id,
  label: o.label,
  depth: o.depth,
});

export default async function UserRoute({ params }: PageProps<"/[org]/users/[id]">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadUsers(session, organization.id)) return <NoPermission what="viewing users" />;

  const [user, assignments, activeRoles, locations, orgUnits] = await Promise.all([
    attempt(() => loadUser(organization.id, id)),
    attempt(() => loadUserAssignments(organization.id, id)),
    attempt(() => loadActiveRoles(organization.id)),
    attempt(() => loadLocationOptions(organization.id)),
    attempt(() => loadOrgUnitOptions(organization.id)),
  ]);
  if (!user.ok) return <ErrorState error={user.error} />;

  return (
    <UserDetail
      user={user.data}
      organizationId={organization.id}
      orgSlug={organization.slug}
      timeZone={organization.timezone}
      canManage={canManageUsers(session, organization.id)}
      canRevoke={canRevokeUserSessions(session, organization.id)}
      canAssign={canAssignRoles(session, organization.id)}
      assignments={assignments.ok ? assignments.data : []}
      roles={activeRoles.ok ? activeRoles.data : []}
      locations={locations.ok ? selectableLocations(locations.data).map(toChoice) : []}
      orgUnits={orgUnits.ok ? orgUnits.data.filter((u) => u.status === "ACTIVE").map(toChoice) : []}
    />
  );
}

import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { UsersPage } from "@/features/identity";
import { canManageUsers, loadUsersScreen } from "@/features/identity/server";

export const metadata: Metadata = { title: "Users & roles" };

export default async function UsersRoute({ params }: PageProps<"/[org]/users">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  const state = await attempt(() => loadUsersScreen(organization.id));
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Users & roles" />
        <ErrorState error={state.error} />
      </>
    );
  }
  return (
    <UsersPage
      organizationId={organization.id}
      orgSlug={organization.slug}
      timeZone={organization.timezone ?? "UTC"}
      state={state.data}
      canManage={canManageUsers(session, organization.id)}
    />
  );
}

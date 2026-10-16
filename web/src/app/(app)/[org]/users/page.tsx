import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { parseSearchParams } from "@/lib/url/search-params";
import { loadWorkspace } from "@/data/session/workspace";
import { UsersPage } from "@/features/identity";
import { USER_FILTERS, canManageUsers, canReadUsers, loadUsersScreen } from "@/features/identity/server";

export const metadata: Metadata = { title: "Users & roles" };

export default async function UsersRoute({ params, searchParams }: PageProps<"/[org]/users">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadUsers(session, organization.id)) return <NoPermission what="viewing users" />;

  const filters = parseSearchParams(USER_FILTERS, raw);
  const state = await attempt(() => loadUsersScreen(organization.id, filters));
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
      filters={filters}
      state={state.data}
      canManage={canManageUsers(session, organization.id)}
    />
  );
}

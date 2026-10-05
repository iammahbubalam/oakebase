import type { Metadata } from "next";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { UserForm } from "@/features/identity";
import { canManageUsers } from "@/features/identity/server";

export const metadata: Metadata = { title: "New user" };

export default async function NewUserRoute({ params }: PageProps<"/[org]/users/new">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;
  if (!canManageUsers(session, organization.id)) return <NoPermission what="creating users" />;
  return (
    <>
      <PageHeader title="New user" description="Username is fixed once saved." />
      <UserForm organizationId={organization.id} orgSlug={organization.slug} />
    </>
  );
}

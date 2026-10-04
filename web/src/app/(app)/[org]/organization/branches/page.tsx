import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { BranchesPage } from "@/features/organization";
import { canCreateBranch, canManageBranch, loadBranches } from "@/features/organization/server";

export const metadata: Metadata = { title: "Branches" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function BranchesRoute({ params }: PageProps<"/[org]/organization/branches">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  const branches = await attempt(() => loadBranches(organization.id));
  if (!branches.ok) return <ErrorState error={branches.error} />;
  return (
    <BranchesPage
      organizationId={organization.id}
      orgSlug={organization.slug}
      branches={branches.data}
      canCreate={canCreateBranch(session, organization.id)}
      manageable={branches.data
        .filter((b) => canManageBranch(session, organization.id, b.id))
        .map((b) => b.id)}
    />
  );
}

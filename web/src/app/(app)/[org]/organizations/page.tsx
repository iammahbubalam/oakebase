import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { OrganizationsPage } from "@/features/organization";
import { canManageOrganizations, loadOrganizations } from "@/features/organization/server";

export const metadata: Metadata = { title: "Companies" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function OrganizationsRoute({ params }: PageProps<"/[org]/organizations">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  if (!canManageOrganizations(workspace.data.session)) return <NoPermission what="managing companies" />;

  const organizations = await attempt(() => loadOrganizations());
  if (!organizations.ok) return <ErrorState error={organizations.error} />;
  return <OrganizationsPage organizations={organizations.data} />;
}

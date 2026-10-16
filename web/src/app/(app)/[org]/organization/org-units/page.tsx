import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { OrgUnitsPage } from "@/features/organization";
import { canReadOrgUnits, loadOrgUnitsScreen } from "@/features/organization/server";

export const metadata: Metadata = { title: "Org units" };

export default async function OrgUnitsRoute({ params }: PageProps<"/[org]/organization/org-units">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadOrgUnits(session, organization.id)) return <NoPermission what="viewing org units" />;

  const screen = await attempt(() => loadOrgUnitsScreen(session, organization.id));
  if (!screen.ok) return <ErrorState error={screen.error} />;
  return <OrgUnitsPage screen={screen.data} orgSlug={organization.slug} />;
}

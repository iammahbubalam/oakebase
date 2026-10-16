import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { LocationsPage } from "@/features/organization";
import { canReadLocations, loadLocationsScreen } from "@/features/organization/server";

export const metadata: Metadata = { title: "Locations" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function LocationsRoute({ params }: PageProps<"/[org]/organization/locations">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadLocations(session, organization.id)) return <NoPermission what="viewing locations" />;

  const screen = await attempt(() => loadLocationsScreen(session, organization.id));
  if (!screen.ok) return <ErrorState error={screen.error} />;
  return <LocationsPage screen={screen.data} orgSlug={organization.slug} />;
}

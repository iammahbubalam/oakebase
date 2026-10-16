import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { LocationTypesPage } from "@/features/organization";
import {
  canManageLocationTypes,
  canReadLocationTypes,
  loadLocationTypes,
} from "@/features/organization/server";

export const metadata: Metadata = { title: "Location types" };

export default async function LocationTypesRoute({
  params,
}: PageProps<"/[org]/organization/location-types">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadLocationTypes(session, organization.id)) return <NoPermission what="viewing location types" />;

  const types = await attempt(() => loadLocationTypes(organization.id));
  if (!types.ok) return <ErrorState error={types.error} />;
  return (
    <LocationTypesPage
      types={types.data}
      organizationId={organization.id}
      orgSlug={organization.slug}
      canManage={canManageLocationTypes(session, organization.id)}
    />
  );
}

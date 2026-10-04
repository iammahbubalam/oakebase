import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { WarehousesPage } from "@/features/organization";
import { canCreateWarehouse, canManageWarehouse, loadWarehouses } from "@/features/organization/server";

export const metadata: Metadata = { title: "Warehouses" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function WarehousesRoute({ params }: PageProps<"/[org]/organization/warehouses">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  const warehouses = await attempt(() => loadWarehouses(organization.id));
  if (!warehouses.ok) return <ErrorState error={warehouses.error} />;
  return (
    <WarehousesPage
      organizationId={organization.id}
      orgSlug={organization.slug}
      warehouses={warehouses.data}
      canCreate={canCreateWarehouse(session, organization.id)}
      manageable={warehouses.data
        .filter((w) => canManageWarehouse(session, organization.id, w.id))
        .map((w) => w.id)}
    />
  );
}

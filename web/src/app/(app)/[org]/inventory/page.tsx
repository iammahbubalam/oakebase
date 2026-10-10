import type { Metadata } from "next";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { InventoryPage } from "@/features/inventory";
import { inventoryLinks } from "@/features/inventory/server";

export const metadata: Metadata = { title: "Inventory" };

export default async function InventoryHubRoute({ params }: PageProps<"/[org]/inventory">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;
  return <InventoryPage orgSlug={organization.slug} links={inventoryLinks(session, organization.id)} />;
}

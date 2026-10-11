import { HubGrid } from "@/components/patterns/hub-grid";
import { PageHeader } from "@/components/patterns/page-header";

export type InventoryLink = { path: string; title: string; description: string };

export function InventoryPage({ orgSlug, links }: { orgSlug: string; links: InventoryLink[] }) {
  return (
    <div className="space-y-6">
      <PageHeader
        title="Inventory"
        description="Stock on hand, movements, adjustments, and warehouse transfers."
      />
      <HubGrid
        orgSlug={orgSlug}
        what="inventory"
        cards={links.map(({ path, ...card }) => ({ href: path, ...card }))}
      />
    </div>
  );
}

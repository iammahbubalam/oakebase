import { HubGrid } from "@/components/patterns/hub-grid";
import { PageHeader } from "@/components/patterns/page-header";

export type SetupLink = { path: string; title: string; description: string };

/** "Catalog setup": the reference lists products are built from. The page passes only what the user may open. */
export function CatalogSetupPage({ orgSlug, links }: { orgSlug: string; links: SetupLink[] }) {
  return (
    <>
      <PageHeader title="Catalog setup" description="The lists products are built from." />
      <HubGrid
        orgSlug={orgSlug}
        what="catalog setup"
        cards={links.map(({ path, ...card }) => ({ href: path, ...card }))}
      />
    </>
  );
}

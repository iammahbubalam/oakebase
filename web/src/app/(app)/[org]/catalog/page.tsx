import type { Metadata } from "next";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { CatalogSetupPage } from "@/features/catalog";
import { catalogSetupLinks } from "@/features/catalog/server";

export const metadata: Metadata = { title: "Catalog setup" };

export default async function CatalogSetupRoute({ params }: PageProps<"/[org]/catalog">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;
  return <CatalogSetupPage orgSlug={organization.slug} links={catalogSetupLinks(session, organization.id)} />;
}

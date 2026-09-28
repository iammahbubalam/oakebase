import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { HomeShortcuts } from "@/features/organization";
import { visibleMenu } from "@/features/registry";

export default async function HomePage({ params }: PageProps<"/[org]">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;
  const entries = visibleMenu(session, organization.id).filter((entry) => entry.href !== "/");
  return <HomeShortcuts displayName={session.displayName} orgSlug={organization.slug} entries={entries} />;
}

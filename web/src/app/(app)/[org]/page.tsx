import { requireSession } from "@/data/session/get-session";
import { resolveOrganization } from "@/data/session/resolve-organization";
import { HomeShortcuts } from "@/features/organization";
import { visibleMenu } from "@/features/registry";

export default async function HomePage({ params }: PageProps<"/[org]">) {
  const [{ org }, session] = await Promise.all([params, requireSession()]);
  const organization = await resolveOrganization(org);
  const entries = visibleMenu(session, organization.id).filter((entry) => entry.href !== "/");
  return <HomeShortcuts displayName={session.displayName} orgSlug={organization.slug} entries={entries} />;
}

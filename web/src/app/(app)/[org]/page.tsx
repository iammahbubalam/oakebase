import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { can } from "@/domain/access";
import { todayDateString } from "@/domain/datetime";
import { Permission } from "@/generated/permissions";
import { HomeShortcuts } from "@/features/organization";
import { visibleMenu } from "@/features/registry";
import { loadDueDeliveries } from "@/features/sales/server";

export default async function HomePage({ params }: PageProps<"/[org]">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;
  const entries = visibleMenu(session, organization.id).filter((entry) => entry.href !== "/");

  const isDefaultName = organization.name.trim().toLowerCase() === "main organization";

  const mayReadSales = can(session, Permission.SALES_READ, {
    type: "ORGANIZATION",
    id: organization.id,
  });

  const dueDeliveries = mayReadSales
    ? await attempt(() => loadDueDeliveries(organization.id, todayDateString(organization.timezone)))
    : null;

  return (
    <HomeShortcuts
      displayName={session.displayName}
      orgSlug={organization.slug}
      entries={entries}
      isDefaultOrganization={isDefaultName}
      dueDeliveries={dueDeliveries?.ok ? dueDeliveries.data : null}
    />
  );
}

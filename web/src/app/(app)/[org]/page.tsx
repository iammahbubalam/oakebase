import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { addDays, todayDateString } from "@/domain/datetime";
import { HomeShortcuts } from "@/features/organization";
import { visibleMenu } from "@/features/registry";
import { canReadSales, demandSummary, loadDemand, loadDueDeliveries } from "@/features/sales/server";

export default async function HomePage({ params }: PageProps<"/[org]">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;
  const entries = visibleMenu(session, organization.id).filter((entry) => entry.href !== "/");

  const isDefaultName = organization.name.trim().toLowerCase() === "main organization";

  const mayReadSales = canReadSales(session, organization.id);

  const today = todayDateString(organization.timezone);
  const tomorrow = addDays(today, 1);
  const [dueDeliveries, demand] = mayReadSales
    ? await Promise.all([
        attempt(() => loadDueDeliveries(organization.id, today)),
        attempt(() => loadDemand(organization.id, tomorrow, {})),
      ])
    : [null, null];

  return (
    <HomeShortcuts
      displayName={session.displayName}
      orgSlug={organization.slug}
      entries={entries}
      isDefaultOrganization={isDefaultName}
      dueDeliveries={dueDeliveries?.ok ? dueDeliveries.data : null}
      demand={demand?.ok ? { date: tomorrow, ...demandSummary(demand.data) } : null}
    />
  );
}

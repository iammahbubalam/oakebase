import type { Metadata } from "next";
import { CapabilityNotice } from "@/components/patterns/capability-notice";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { CountForm } from "@/features/inventory";
import { canAdjustAt, canCountAnywhere, canCountAt } from "@/features/inventory/server";
import { hasUsablePlace, loadPlaceChoices } from "@/features/organization/server";

export const metadata: Metadata = { title: "New stock count" };

export default async function NewCountRoute({ params }: PageProps<"/[org]/inventory/counts/new">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canCountAnywhere(session, organization.id)) return <NoPermission what="counting stock" />;

  // Two keys (rule 18): only places this person may count; one not set up to hold stock stays, disabled with the reason.
  const places = await loadPlaceChoices(organization.id, {
    capability: "HOLD_STOCK",
    notSetUp: "isn't set up to hold stock",
    permitted: (locationId) => canCountAt(session, organization.id, locationId),
  });
  if (!hasUsablePlace(places)) {
    return (
      <>
        <PageHeader title="New stock count" />
        <CapabilityNotice
          what="No place you can count is set up to hold stock."
          fix="Switch “holds stock” on for a place under Organization → Locations — a manager of that place, or of what contains it, can."
        />
      </>
    );
  }
  return (
    <CountForm
      organizationId={organization.id}
      orgSlug={organization.slug}
      timeZone={organization.timezone}
      places={places}
      prefillAt={places.filter((p) => canAdjustAt(session, organization.id, p.id)).map((p) => p.id)}
    />
  );
}

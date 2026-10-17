import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { loadUnitOptions } from "@/features/catalog/server";
import { OpeningStockForm } from "@/features/inventory";
import { canAdjustAnywhere, loadAdjustmentReferences } from "@/features/inventory/server";

export const metadata: Metadata = { title: "Opening stock" };

export default async function OpeningStockRoute({ params }: PageProps<"/[org]/inventory/opening-stock">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canAdjustAnywhere(session, organization.id)) {
    return <NoPermission what="entering opening stock" />;
  }

  const [references, units] = await Promise.all([
    attempt(() => loadAdjustmentReferences(session, organization.id)),
    attempt(() => loadUnitOptions()),
  ]);
  if (!references.ok) return <ErrorState error={references.error} />;

  return (
    <>
      <PageHeader
        title="Opening stock"
        description="What each place holds the day you start. Each product is recorded as stock in, at its cost, and the books open with the same value."
      />
      <OpeningStockForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        currency={organization.baseCurrency}
        places={references.data.locations}
        units={units.ok ? units.data : []}
      />
    </>
  );
}

import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { UnitsPage } from "@/features/catalog";
import { canManageUnits, loadUnitsScreen } from "@/features/catalog/server";

export const metadata: Metadata = { title: "Units of measure" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function UnitsRoute({ params }: PageProps<"/[org]/catalog/units">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  const state = await attempt(() => loadUnitsScreen());
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Units of measure" />
        <ErrorState error={state.error} />
      </>
    );
  }
  return (
    <UnitsPage
      organizationId={organization.id}
      orgSlug={organization.slug}
      state={state.data}
      canManage={canManageUnits(session, organization.id)}
    />
  );
}

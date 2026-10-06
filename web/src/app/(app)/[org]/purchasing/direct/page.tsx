import type { Metadata } from "next";
import { HydrationBoundary } from "@tanstack/react-query";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { DirectPurchasesTable } from "@/features/purchasing";
import { canReadPurchasing, loadDirectPurchasesScreen } from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Direct Purchases" };

export default async function DirectPurchasesRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/direct">) {
  const { org } = await params;
  const { supplierId, warehouseId, from, to } = await searchParams;

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="viewing direct purchases" />;
  }

  const filters = {
    supplierId: typeof supplierId === "string" ? supplierId : undefined,
    warehouseId: typeof warehouseId === "string" ? warehouseId : undefined,
    from: typeof from === "string" ? from : undefined,
    to: typeof to === "string" ? to : undefined,
  };

  const state = await attempt(() => loadDirectPurchasesScreen(organization.id, filters));
  if (!state.ok) return null;

  return (
    <HydrationBoundary state={state.data}>
      <DirectPurchasesTable organizationId={organization.id} orgSlug={organization.slug} filters={filters} />
    </HydrationBoundary>
  );
}

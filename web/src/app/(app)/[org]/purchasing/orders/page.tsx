import type { Metadata } from "next";
import { HydrationBoundary } from "@tanstack/react-query";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { PurchaseOrdersTable, type POStatus } from "@/features/purchasing";
import { canReadPurchasing, loadPurchaseOrdersScreen } from "@/features/purchasing/server";
import { NoPermission } from "@/components/patterns/no-permission";

export const metadata: Metadata = { title: "Purchase Orders" };

export default async function PurchaseOrdersRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/orders">) {
  const { org } = await params;
  const { status } = await searchParams;

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="viewing purchase orders" />;
  }

  const statusParam = typeof status === "string" ? (status as POStatus) : undefined;

  const state = await attempt(() => loadPurchaseOrdersScreen(organization.id, statusParam));
  if (!state.ok) return null;

  return (
    <HydrationBoundary state={state.data}>
      <PurchaseOrdersTable organizationId={organization.id} orgSlug={organization.slug} />
    </HydrationBoundary>
  );
}

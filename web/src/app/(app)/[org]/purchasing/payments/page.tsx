import type { Metadata } from "next";
import { HydrationBoundary } from "@tanstack/react-query";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SupplierPaymentsTable } from "@/features/purchasing";
import { canReadPurchasing, loadSupplierPaymentsScreen } from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Supplier Payments" };

export default async function SupplierPaymentsRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/payments">) {
  const { org } = await params;
  const { supplierId, branchId, from, to } = await searchParams;

  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasing(session, organization.id)) {
    return <NoPermission what="viewing supplier payments" />;
  }

  const filters = {
    supplierId: typeof supplierId === "string" ? supplierId : undefined,
    branchId: typeof branchId === "string" ? branchId : undefined,
    from: typeof from === "string" ? from : undefined,
    to: typeof to === "string" ? to : undefined,
  };

  const state = await attempt(() => loadSupplierPaymentsScreen(organization.id, filters));
  if (!state.ok) return null;

  return (
    <HydrationBoundary state={state.data}>
      <SupplierPaymentsTable organizationId={organization.id} orgSlug={organization.slug} filters={filters} />
    </HydrationBoundary>
  );
}

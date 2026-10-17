import { loadProductPick, loadUnitOptions } from "@/features/catalog/server";
import { isUuid } from "@/lib/url/ids";
import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { AdjustmentForm } from "@/features/inventory";
import { canAdjustAnywhere, loadAdjustmentReferences } from "@/features/inventory/server";

export const metadata: Metadata = { title: "New stock adjustment" };

export default async function NewAdjustmentRoute({
  params,
  searchParams,
}: PageProps<"/[org]/inventory/adjustments/new">) {
  const [{ org }, { locationId, productId }] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canAdjustAnywhere(session, organization.id)) {
    return <NoPermission what="recording stock adjustments" />;
  }

  const wanted = typeof productId === "string" && isUuid(productId) ? productId : undefined;
  const [references, units] = await Promise.all([
    attempt(() => loadAdjustmentReferences(session, organization.id)),
    attempt(() => loadUnitOptions()),
  ]);
  if (!references.ok) return <ErrorState error={references.error} />;
  const { locations } = references.data;
  const unitList = units.ok ? units.data : [];
  const defaultProduct = wanted
    ? await attempt(() => loadProductPick(organization.id, wanted, unitList))
    : undefined;

  return (
    <AdjustmentForm
      organizationId={organization.id}
      orgSlug={organization.slug}
      timeZone={organization.timezone}
      // Only the places this user may adjust (INVENTORY.ADJUST at the place or a container above it).
      locations={locations}
      units={unitList}
      defaultLocationId={typeof locationId === "string" ? locationId : undefined}
      defaultProduct={defaultProduct?.ok ? defaultProduct.data : undefined}
    />
  );
}

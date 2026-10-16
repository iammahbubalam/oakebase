import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { CapabilityNotice } from "@/components/patterns/capability-notice";
import { hasUsablePlace, loadPlaceChoices } from "@/features/organization/server";
import { DirectPurchaseForm } from "@/features/purchasing";
import {
  canDirectPurchase,
  RECEIVING_FIX,
  canDirectPurchaseAt,
  loadDirectPurchaseReferences,
} from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Record Direct Purchase" };

export default async function NewDirectPurchaseRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/direct/new">) {
  const [{ org }, query] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canDirectPurchase(session, organization.id)) {
    return <NoPermission what="recording direct purchases" />;
  }

  const references = await attempt(() => loadDirectPurchaseReferences(organization.id));
  if (!references.ok) return <ErrorState error={references.error} />;
  const { suppliers, products, units } = references.data;
  const pick = (value: string | string[] | undefined) => (typeof value === "string" ? value : undefined);

  // Two keys (rule 18): only places the person may buy into; a place not set up to receive stays, disabled with the reason.
  const places = await loadPlaceChoices(organization.id, {
    capability: "RECEIVE",
    notSetUp: "isn't set up to receive goods",
    permitted: (locationId) => canDirectPurchaseAt(session, organization.id, locationId),
  });
  if (!hasUsablePlace(places)) {
    return (
      <>
        <PageHeader title="Record direct purchase" />
        <CapabilityNotice what="No place is set up to receive goods yet." fix={RECEIVING_FIX} />
      </>
    );
  }
  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <PageHeader
        title="Record direct purchase"
        description="Goods bought and received at once, without a purchase order."
      />
      <DirectPurchaseForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        currency={organization.baseCurrency}
        places={places}
        suppliers={suppliers}
        products={products}
        units={units}
        defaultLocationId={pick(query.locationId)}
        defaultSupplierId={pick(query.supplierId)}
      />
    </div>
  );
}

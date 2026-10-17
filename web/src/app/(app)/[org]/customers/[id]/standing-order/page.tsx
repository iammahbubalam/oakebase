import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { isUuid } from "@/lib/url/ids";
import Link from "next/link";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { todayDateString } from "@/domain/datetime";
import { loadProductPick, loadUnitOptions } from "@/features/catalog/server";
import { loadCustomer } from "@/features/customer/server";
import { CapabilityNotice } from "@/components/patterns/capability-notice";
import { hasUsablePlace, loadPlaceChoices } from "@/features/organization/server";
import { StandingOrder, TemplateView } from "@/features/sales";
import {
  canManageTemplatesAnywhere,
  SELLING_FIX,
  canManageTemplatesAt,
  canReadSales,
  loadCustomerTemplates,
} from "@/features/sales/server";
import { orgPath } from "@/lib/url/org-path";

export const metadata: Metadata = { title: "Standing order" };

export default async function StandingOrderRoute({
  params,
}: PageProps<"/[org]/customers/[id]/standing-order">) {
  const { org, id } = await params;
  if (!isUuid(id)) notFound();
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSales(session, organization.id)) {
    return <NoPermission what="viewing standing orders" />;
  }

  const mayManageSomewhere = canManageTemplatesAnywhere(session, organization.id);
  const [customer, templates, places, units] = await Promise.all([
    attempt(() => loadCustomer(organization.id, id)),
    attempt(() => loadCustomerTemplates(organization.id, id)),
    mayManageSomewhere
      ? attempt(() =>
          loadPlaceChoices(organization.id, {
            capability: "SELL",
            notSetUp: "isn't set up to sell",
            permitted: (locationId) => canManageTemplatesAt(session, organization.id, locationId),
          }),
        )
      : Promise.resolve(null),
    mayManageSomewhere ? attempt(() => loadUnitOptions()) : Promise.resolve(null),
  ]);
  if (!customer.ok) return <ErrorState error={customer.error} />;

  // An existing standing order is managed at the place it delivers from; a new one by anyone who manages somewhere.
  const live = templates.ok ? templates.data.live : null;
  const canManage = live
    ? canManageTemplatesAt(session, organization.id, live.locationId)
    : mayManageSomewhere;
  const references = places?.ok && units?.ok ? { places: places.data, units: units.data } : null;
  // The products the live standing order already names (a few reads, not the catalog): each slot shows its product by name.
  const named =
    references && live
      ? await Promise.all(
          [...new Set(live.slots.map((slot) => slot.productId))].map((productId) =>
            attempt(() => loadProductPick(organization.id, productId, references.units)),
          ),
        )
      : [];
  const knownProducts = named.flatMap((product) => (product.ok && product.data ? [product.data] : []));
  // A new standing order needs a place that can sell; when none can, say where to fix that (an existing one stays editable).
  const noSellingPlace = !live && references !== null && !hasUsablePlace(references.places);

  return (
    <div className="space-y-6">
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(organization.slug, "/customers")} className="hover:underline">
          Customers
        </Link>
        <span aria-hidden> / </span>
        <Link href={orgPath(organization.slug, `/customers/${customer.data.id}`)} className="hover:underline">
          {customer.data.name}
        </Link>
        <span aria-hidden> / </span>
        <span>Standing order</span>
      </nav>

      <PageHeader
        title={`Standing order: ${customer.data.name}`}
        description="What this customer receives regularly. Each morning, Due deliveries turns what is due into draft sales orders."
      />

      {!templates.ok ? (
        <ErrorState error={templates.error} />
      ) : canManage && !references ? (
        <ErrorState error={(places?.ok === false && places.error) || (units?.ok === false && units.error)} />
      ) : (
        <>
          {noSellingPlace && <CapabilityNotice what="No place is set up to sell yet." fix={SELLING_FIX} />}
          <StandingOrder
            organizationId={organization.id}
            customerId={customer.data.id}
            today={todayDateString(organization.timezone)}
            places={references?.places ?? []}
            units={references?.units ?? []}
            knownProducts={knownProducts}
            template={templates.data.live}
            canManage={canManage}
          />
          {templates.data.archived.length > 0 && (
            <section aria-labelledby="st-history" className="space-y-3">
              <h2 id="st-history" className="text-base font-semibold">
                Earlier standing orders
              </h2>
              {templates.data.archived.map((t) => (
                <TemplateView key={t.id} template={t} />
              ))}
            </section>
          )}
        </>
      )}
    </div>
  );
}

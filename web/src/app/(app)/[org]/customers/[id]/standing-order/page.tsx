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
import { loadProductOptions } from "@/features/catalog/server";
import { loadCustomer } from "@/features/customer/server";
import { loadLocationOptions, locationChoices } from "@/features/organization/server";
import { StandingOrder, TemplateView } from "@/features/sales";
import {
  canManageTemplatesAnywhere,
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
  const [customer, templates, locations, products] = await Promise.all([
    attempt(() => loadCustomer(organization.id, id)),
    attempt(() => loadCustomerTemplates(organization.id, id)),
    mayManageSomewhere ? attempt(() => loadLocationOptions(organization.id)) : Promise.resolve(null),
    mayManageSomewhere ? attempt(() => loadProductOptions(organization.id)) : Promise.resolve(null),
  ]);
  if (!customer.ok) return <ErrorState error={customer.error} />;

  // An existing standing order is managed at the place it delivers from; a new one by anyone who manages somewhere.
  const live = templates.ok ? templates.data.live : null;
  const canManage = live
    ? canManageTemplatesAt(session, organization.id, live.locationId)
    : mayManageSomewhere;
  const references = locations?.ok && products?.ok ? { locations, products } : null;
  const places = locationChoices(references?.locations.data ?? [], {
    capability: "SELL",
    notSetUp: "isn't set up to sell",
    permitted: (locationId) => canManageTemplatesAt(session, organization.id, locationId),
  });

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
        <ErrorState
          error={(locations?.ok === false && locations.error) || (products?.ok === false && products.error)}
        />
      ) : (
        <>
          <StandingOrder
            organizationId={organization.id}
            customerId={customer.data.id}
            today={todayDateString(organization.timezone)}
            places={places}
            products={references?.products.data ?? []}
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

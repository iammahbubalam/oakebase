import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { PartyFilter } from "@/components/patterns/party-filter.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { DeliveriesToInvoice, SalesInvoiceForm } from "@/features/sales";
import {
  canInvoiceAnywhere,
  canInvoiceSales,
  loadInvoiceContext,
  loadInvoiceableDeliveries,
} from "@/features/sales/server";
import { loadCustomerOptions } from "@/features/customer/server";
import { idParam } from "@/lib/url/filter-fields";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Record sales invoice" };

/**
 * Two steps in one route: no `?deliveryId=` → choose which delivery the invoice is for; with it → the form,
 * pre-filled from that delivery and its order's prices.
 */
export default async function NewSalesInvoiceRoute({
  params,
  searchParams,
}: PageProps<"/[org]/sales/invoices/new">) {
  const [{ org }, query] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canInvoiceAnywhere(session, organization.id)) {
    return <NoPermission what="recording sales invoices" />;
  }

  const deliveryId = typeof query.deliveryId === "string" ? query.deliveryId : undefined;
  if (!deliveryId) {
    const { customerId } = parseSearchParams({ customerId: idParam() }, query);
    const [deliveries, partyOptions] = await Promise.all([
      attempt(() => loadInvoiceableDeliveries(organization.id, customerId)),
      attempt(() => loadCustomerOptions(organization.id)),
    ]);
    return (
      <>
        <PageHeader title="Record sales invoice" description="Choose the delivery the invoice is for." />
        <PartyFilter
          label="Customer"
          param="customerId"
          value={customerId}
          options={partyOptions.ok ? partyOptions.data.map((p) => ({ id: p.id, label: p.name })) : []}
        />
        {deliveries.ok ? (
          <DeliveriesToInvoice
            deliveries={deliveries.data}
            orgSlug={organization.slug}
            timeZone={organization.timezone}
          />
        ) : (
          <ErrorState error={deliveries.error} />
        )}
      </>
    );
  }

  const delivery = await attempt(() => loadInvoiceContext(organization.id, deliveryId));
  if (!delivery.ok) {
    return (
      <>
        <PageHeader title="Record sales invoice" />
        <ErrorState error={delivery.error} />
      </>
    );
  }
  if (!canInvoiceSales(session, organization.id, delivery.data.warehouseId)) {
    return <NoPermission what={`invoicing deliveries from ${delivery.data.warehouseCode}`} />;
  }
  return (
    <>
      <PageHeader
        title="Record sales invoice"
        description="Check the quantities and prices before billing."
      />
      <SalesInvoiceForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        currency={organization.baseCurrency}
        delivery={delivery.data}
      />
    </>
  );
}

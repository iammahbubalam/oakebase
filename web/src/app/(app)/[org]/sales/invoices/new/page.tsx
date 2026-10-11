import type { Metadata } from "next";
import Link from "next/link";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import { PartyFilter } from "@/components/patterns/party-filter.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { DeliveriesToInvoice, SalesInvoiceForm, canInvoiceDeliveryStatus } from "@/features/sales";
import {
  canInvoiceAnywhere,
  canInvoiceSales,
  loadInvoiceContext,
  loadInvoiceableDeliveries,
} from "@/features/sales/server";
import { loadCustomerOptions } from "@/features/customer/server";
import { idParam } from "@/lib/url/filter-fields";
import { orgPath } from "@/lib/url/org-path";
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
  if (!canInvoiceDeliveryStatus(delivery.data.invoiceStatus) || delivery.data.lines.length === 0) {
    return (
      <>
        <PageHeader title="Record sales invoice" />
        <EmptyState title={`${delivery.data.deliveryNo} has nothing left to invoice`}>
          {delivery.data.invoiceStatus === "NOT_BILLABLE"
            ? "It was reversed, or is itself a reversal, so it cannot be billed."
            : "Everything delivered on it is already on a sales invoice."}{" "}
          <Link
            className="underline"
            href={orgPath(organization.slug, `/sales/deliveries/${delivery.data.id}`)}
          >
            Back to the delivery
          </Link>
        </EmptyState>
      </>
    );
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

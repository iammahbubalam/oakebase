import type { Metadata } from "next";
import Link from "next/link";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { EmptyState } from "@/components/patterns/empty-state";
import { PageHeader } from "@/components/patterns/page-header";
import { PartyFilter } from "@/components/patterns/party-filter.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { InvoiceForm, ReceiptsToInvoice, canInvoiceStatus } from "@/features/purchasing";
import {
  canInvoicePurchasing,
  loadInvoiceContext,
  loadInvoiceableReceipts,
} from "@/features/purchasing/server";
import { loadSupplierOptions } from "@/features/supplier/server";
import { idParam } from "@/lib/url/filter-fields";
import { orgPath } from "@/lib/url/org-path";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Record supplier invoice" };

/**
 * Two steps in one route: no `?receiptId=` → choose which delivery the invoice is for; with it → the form,
 * pre-filled from that receipt.
 */
export default async function NewSupplierInvoiceRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/invoices/new">) {
  const [{ org }, query] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canInvoicePurchasing(session, organization.id)) {
    return <NoPermission what="recording supplier invoices" />;
  }

  const receiptId = typeof query.receiptId === "string" ? query.receiptId : undefined;
  if (!receiptId) {
    const { supplierId } = parseSearchParams({ supplierId: idParam() }, query);
    const [receipts, partyOptions] = await Promise.all([
      attempt(() => loadInvoiceableReceipts(organization.id, supplierId)),
      attempt(() => loadSupplierOptions(organization.id)),
    ]);
    return (
      <>
        <PageHeader title="Record supplier invoice" description="Choose the delivery the invoice is for." />
        <PartyFilter
          label="Supplier"
          param="supplierId"
          value={supplierId}
          options={partyOptions.ok ? partyOptions.data.map((p) => ({ id: p.id, label: p.name })) : []}
        />
        {receipts.ok ? (
          <ReceiptsToInvoice
            receipts={receipts.data}
            orgSlug={organization.slug}
            timeZone={organization.timezone}
          />
        ) : (
          <ErrorState error={receipts.error} />
        )}
      </>
    );
  }

  const receipt = await attempt(() => loadInvoiceContext(organization.id, receiptId));
  if (!receipt.ok) {
    return (
      <>
        <PageHeader title="Record supplier invoice" />
        <ErrorState error={receipt.error} />
      </>
    );
  }
  if (!canInvoiceStatus(receipt.data.invoiceStatus) || receipt.data.lines.length === 0) {
    return (
      <>
        <PageHeader title="Record supplier invoice" />
        <EmptyState title={`${receipt.data.grnNo} has nothing left to invoice`}>
          {receipt.data.invoiceStatus === "NOT_BILLABLE"
            ? "It was reversed, or is itself a reversal, so it cannot be billed."
            : "Everything received on it is already on a supplier invoice."}{" "}
          <Link
            className="underline"
            href={orgPath(organization.slug, `/purchasing/receipts/${receipt.data.id}`)}
          >
            Back to the receipt
          </Link>
        </EmptyState>
      </>
    );
  }
  return (
    <>
      <PageHeader
        title="Record supplier invoice"
        description="Check the figures against the supplier's paper invoice."
      />
      <InvoiceForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        currency={organization.baseCurrency}
        receipt={receipt.data}
      />
    </>
  );
}

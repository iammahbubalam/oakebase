import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { PartyFilter } from "@/components/patterns/party-filter.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { CustomerReceiptForm, OpenReceivables } from "@/features/sales";
import { canReceiveMoneyAnywhere, loadOpenReceivables, loadReceivableInvoice } from "@/features/sales/server";
import { loadCustomerOptions } from "@/features/customer/server";
import { idParam } from "@/lib/url/filter-fields";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Record customer receipt" };

/**
 * Two steps in one route: no `?invoiceId=` → choose which invoice the money is for (everything still owed);
 * with it → the form, pre-filled with that invoice's outstanding balance.
 */
export default async function NewCustomerReceiptRoute({
  params,
  searchParams,
}: PageProps<"/[org]/sales/receipts/new">) {
  const [{ org }, query] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReceiveMoneyAnywhere(session, organization.id)) {
    return <NoPermission what="recording customer receipts" />;
  }

  const invoiceId = typeof query.invoiceId === "string" ? query.invoiceId : undefined;
  if (!invoiceId) {
    const { customerId } = parseSearchParams({ customerId: idParam() }, query);
    const [invoices, partyOptions] = await Promise.all([
      attempt(() => loadOpenReceivables(organization.id, customerId)),
      attempt(() => loadCustomerOptions(organization.id)),
    ]);
    return (
      <>
        <PageHeader title="Record customer receipt" description="Choose the invoice the money is for." />
        <PartyFilter
          label="Customer"
          param="customerId"
          value={customerId}
          options={partyOptions.ok ? partyOptions.data.map((p) => ({ id: p.id, label: p.name })) : []}
        />
        {invoices.ok ? (
          <OpenReceivables
            invoices={invoices.data}
            orgSlug={organization.slug}
            currency={organization.baseCurrency}
            timeZone={organization.timezone}
          />
        ) : (
          <ErrorState error={invoices.error} />
        )}
      </>
    );
  }

  const invoice = await attempt(() => loadReceivableInvoice(organization.id, invoiceId));
  if (!invoice.ok) {
    return (
      <>
        <PageHeader title="Record customer receipt" />
        <ErrorState error={invoice.error} />
      </>
    );
  }
  return (
    <>
      <PageHeader
        title="Record customer receipt"
        description="The whole outstanding balance is pre-filled."
      />
      <CustomerReceiptForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        currency={organization.baseCurrency}
        invoice={invoice.data}
      />
    </>
  );
}

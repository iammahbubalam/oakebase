import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { PartyFilter } from "@/components/patterns/party-filter.client";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { OpenPayables, PaymentForm } from "@/features/purchasing";
import { canPayPurchasing, loadOpenPayables, loadPayableDocument } from "@/features/purchasing/server";
import { loadSupplierOptions } from "@/features/supplier/server";
import { idParam } from "@/lib/url/filter-fields";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Record supplier payment" };

/**
 * Two steps in one route: no document → choose what to pay (everything still owed); with
 * `?documentType=&documentId=` → the form, pre-filled with that document's outstanding balance.
 */
export default async function NewSupplierPaymentRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/payments/new">) {
  const [{ org }, query] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canPayPurchasing(session, organization.id)) {
    return <NoPermission what="recording supplier payments" />;
  }

  const type =
    query.documentType === "SUPPLIER_INVOICE" || query.documentType === "DIRECT_PURCHASE"
      ? query.documentType
      : undefined;
  const id = typeof query.documentId === "string" ? query.documentId : undefined;

  if (!type || !id) {
    const { supplierId } = parseSearchParams({ supplierId: idParam() }, query);
    const [documents, partyOptions] = await Promise.all([
      attempt(() => loadOpenPayables(organization.id, supplierId)),
      attempt(() => loadSupplierOptions(organization.id)),
    ]);
    return (
      <>
        <PageHeader title="Record supplier payment" description="Choose what you are paying." />
        <PartyFilter
          label="Supplier"
          param="supplierId"
          value={supplierId}
          options={partyOptions.ok ? partyOptions.data.map((p) => ({ id: p.id, label: p.name })) : []}
        />
        {documents.ok ? (
          <OpenPayables
            documents={documents.data}
            orgSlug={organization.slug}
            currency={organization.baseCurrency}
            timeZone={organization.timezone}
          />
        ) : (
          <ErrorState error={documents.error} />
        )}
      </>
    );
  }

  const document = await attempt(() => loadPayableDocument(organization.id, type, id));
  if (!document.ok) {
    return (
      <>
        <PageHeader title="Record supplier payment" />
        <ErrorState error={document.error} />
      </>
    );
  }
  return (
    <>
      <PageHeader
        title="Record supplier payment"
        description="The whole outstanding balance is pre-filled."
      />
      <PaymentForm
        organizationId={organization.id}
        orgSlug={organization.slug}
        timeZone={organization.timezone}
        currency={organization.baseCurrency}
        document={document.data}
      />
    </>
  );
}

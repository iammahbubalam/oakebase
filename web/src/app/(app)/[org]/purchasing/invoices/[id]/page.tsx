import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SupplierInvoiceDetailView } from "@/features/purchasing";
import {
  canReadPurchasingFinance,
  loadSupplierInvoiceDetail,
  canPayPurchasing,
} from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Supplier Invoice Detail" };

export default async function SupplierInvoiceDetailRoute({
  params,
}: PageProps<"/[org]/purchasing/invoices/[id]">) {
  const { org, id } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasingFinance(session, organization.id)) {
    return <NoPermission what="viewing supplier invoices" />;
  }

  const invoice = await attempt(() => loadSupplierInvoiceDetail(organization.id, id));
  if (!invoice.ok) return <ErrorState error={invoice.error} />;

  return (
    <SupplierInvoiceDetailView
      orgSlug={organization.slug}
      canPay={canPayPurchasing(session, organization.id)}
      currency={organization.baseCurrency}

      invoice={invoice.data}
    />
  );
}

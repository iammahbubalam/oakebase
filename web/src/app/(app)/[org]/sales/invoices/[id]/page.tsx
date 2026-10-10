import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SalesInvoiceDetailView } from "@/features/sales";
import { canReadSalesFinance, canReceiveMoney, loadSalesInvoiceDetail } from "@/features/sales/server";

export const metadata: Metadata = { title: "Sales invoice" };

export default async function SalesInvoiceRoute({ params }: PageProps<"/[org]/sales/invoices/[id]">) {
  const { org, id } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadSalesFinance(session, organization.id)) {
    return <NoPermission what="viewing sales invoices" />;
  }

  const invoice = await attempt(() => loadSalesInvoiceDetail(organization.id, id));
  if (!invoice.ok) return <ErrorState error={invoice.error} />;

  return (
    <SalesInvoiceDetailView
      invoice={invoice.data}
      orgSlug={organization.slug}
      currency={organization.baseCurrency}
      timeZone={organization.timezone}
      canReceive={canReceiveMoney(session, organization.id)}
    />
  );
}

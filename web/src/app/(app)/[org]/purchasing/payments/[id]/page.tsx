import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SupplierPaymentDetailView } from "@/features/purchasing";
import { canReadPurchasingFinance, loadSupplierPaymentDetail } from "@/features/purchasing/server";

export const metadata: Metadata = { title: "Supplier Payment Detail" };

export default async function SupplierPaymentDetailRoute({
  params,
}: PageProps<"/[org]/purchasing/payments/[id]">) {
  const { org, id } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null;
  const { session, organization } = workspace.data;

  if (!canReadPurchasingFinance(session, organization.id)) {
    return <NoPermission what="viewing supplier payments" />;
  }

  const payment = await attempt(() => loadSupplierPaymentDetail(organization.id, id));
  if (!payment.ok) return <ErrorState error={payment.error} />;

  return (
    <SupplierPaymentDetailView
      currency={organization.baseCurrency}
      timeZone={organization.timezone}
      payment={payment.data}
    />
  );
}

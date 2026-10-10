import type { Metadata } from "next";
import { HydrationBoundary } from "@tanstack/react-query";
import { ErrorState } from "@/components/patterns/error-state.client";
import { NoPermission } from "@/components/patterns/no-permission";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SupplierPaymentsTable } from "@/features/purchasing";
import {
  PAYMENT_FILTERS,
  canReadPurchasingFinance,
  loadSupplierPaymentsScreen,
} from "@/features/purchasing/server";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Supplier Payments" };

export default async function SupplierPaymentsRoute({
  params,
  searchParams,
}: PageProps<"/[org]/purchasing/payments">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  if (!canReadPurchasingFinance(session, organization.id)) {
    return <NoPermission what="viewing supplier payments" />;
  }

  const filters = parseSearchParams(PAYMENT_FILTERS, raw);
  const state = await attempt(() => loadSupplierPaymentsScreen(organization.id, filters));
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Supplier payments" />
        <ErrorState error={state.error} />
      </>
    );
  }

  return (
    <>
      <PageHeader title="Supplier payments" description="Money paid to suppliers." />
      <HydrationBoundary state={state.data}>
        <SupplierPaymentsTable
          currency={organization.baseCurrency}
          timeZone={organization.timezone}
          organizationId={organization.id}
          orgSlug={organization.slug}
          filters={filters}
        />
      </HydrationBoundary>
    </>
  );
}

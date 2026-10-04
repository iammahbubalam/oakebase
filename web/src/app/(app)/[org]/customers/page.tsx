import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { CustomersPage } from "@/features/customer";
import { CUSTOMER_FILTERS, canManageCustomers, loadCustomersScreen } from "@/features/customer/server";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Customers" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function CustomersRoute({ params, searchParams }: PageProps<"/[org]/customers">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  const filters = parseSearchParams(CUSTOMER_FILTERS, raw);
  const state = await attempt(() => loadCustomersScreen(organization.id, filters));
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Customers" />
        <ErrorState error={state.error} />
      </>
    );
  }
  return (
    <CustomersPage
      organizationId={organization.id}
      orgSlug={organization.slug}
      filters={filters}
      state={state.data}
      canManage={canManageCustomers(session, organization.id)}
    />
  );
}

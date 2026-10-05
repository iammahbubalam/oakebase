import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { SuppliersPage } from "@/features/supplier";
import { SUPPLIER_FILTERS, canManageSuppliers, loadSuppliersScreen } from "@/features/supplier/server";
import { parseSearchParams } from "@/lib/url/search-params";

export const metadata: Metadata = { title: "Suppliers" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function SuppliersRoute({ params, searchParams }: PageProps<"/[org]/suppliers">) {
  const [{ org }, raw] = await Promise.all([params, searchParams]);
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  const filters = parseSearchParams(SUPPLIER_FILTERS, raw);
  const state = await attempt(() => loadSuppliersScreen(organization.id, filters));
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Suppliers" />
        <ErrorState error={state.error} />
      </>
    );
  }
  return (
    <SuppliersPage
      organizationId={organization.id}
      orgSlug={organization.slug}
      filters={filters}
      state={state.data}
      canManage={canManageSuppliers(session, organization.id)}
    />
  );
}

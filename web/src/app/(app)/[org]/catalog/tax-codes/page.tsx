import type { Metadata } from "next";
import { ErrorState } from "@/components/patterns/error-state.client";
import { PageHeader } from "@/components/patterns/page-header";
import { attempt } from "@/data/api/attempt";
import { loadWorkspace } from "@/data/session/workspace";
import { TaxCodesPage } from "@/features/catalog";
import { canManageTaxCodes, loadTaxCodesScreen } from "@/features/catalog/server";

export const metadata: Metadata = { title: "Tax codes" };

// Thin on purpose (rule B4): read params, call the area's loader, render its component.
export default async function TaxCodesRoute({ params }: PageProps<"/[org]/catalog/tax-codes">) {
  const { org } = await params;
  const workspace = await attempt(() => loadWorkspace(org));
  if (!workspace.ok) return null; // the layout shows the error
  const { session, organization } = workspace.data;

  const state = await attempt(() => loadTaxCodesScreen());
  if (!state.ok) {
    return (
      <>
        <PageHeader title="Tax codes" />
        <ErrorState error={state.error} />
      </>
    );
  }
  return (
    <TaxCodesPage
      organizationId={organization.id}
      orgSlug={organization.slug}
      state={state.data}
      canManage={canManageTaxCodes(session, organization.id)}
    />
  );
}

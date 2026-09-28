import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import { InfoIcon } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { orgPath } from "@/lib/url/org-path";
import { NewTaxCodeButton } from "./tax-code-actions.client";
import { TaxCodesTable } from "./tax-codes-table.client";

/** Tax codes (W-038). Recorded for the VAT phase; nothing calculates tax yet (rule A8). */
export function TaxCodesPage({
  organizationId,
  orgSlug,
  state,
  canManage,
}: {
  organizationId: string;
  orgSlug: string;
  state: DehydratedState;
  canManage: boolean;
}) {
  return (
    <>
      <nav aria-label="Breadcrumb" className="mb-2 text-sm text-muted-foreground">
        <Link href={orgPath(orgSlug, "/catalog")} className="hover:underline">
          Catalog setup
        </Link>
        <span aria-hidden> / </span>Tax codes
      </nav>
      <PageHeader
        title="Tax codes"
        description="Rates set by NBR, shared by every organization in this installation."
        actions={canManage ? <NewTaxCodeButton organizationId={organizationId} /> : null}
      />
      <p className="mb-4 flex items-center gap-2 rounded-lg bg-status-info px-3 py-2 text-sm text-status-info-foreground">
        <InfoIcon className="size-4 shrink-0" aria-hidden />
        Tax codes are recorded for later. No tax is calculated on orders or invoices yet — VAT is a later
        phase.
      </p>
      <HydrationBoundary state={state}>
        <TaxCodesTable organizationId={organizationId} canManage={canManage} />
      </HydrationBoundary>
    </>
  );
}

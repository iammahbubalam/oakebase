import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import { PlusIcon } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { SearchBox } from "@/components/patterns/search-box.client";
import { buttonVariants } from "@/components/ui/button";
import { orgPath } from "@/lib/url/org-path";
import type { CustomerFilters } from "../schemas";
import { CustomersTable } from "./customers-table.client";
import { PhoneLookup } from "./phone-lookup.client";
import { StageTabs } from "./stage-tabs";

/** The customers screen (W-040): search, stage filter, the counter's phone lookup, the list. */
export function CustomersPage({
  organizationId,
  orgSlug,
  filters,
  state,
  canManage,
}: {
  organizationId: string;
  orgSlug: string;
  filters: CustomerFilters;
  state: DehydratedState;
  canManage: boolean;
}) {
  return (
    <>
      <PageHeader
        title="Customers"
        description="Leads, prospects and the shops you sell to."
        actions={
          canManage ? (
            <Link href={orgPath(orgSlug, "/customers/new")} className={buttonVariants({ size: "sm" })}>
              <PlusIcon data-icon="inline-start" />
              New customer
            </Link>
          ) : null
        }
      />
      <div className="mb-4 flex flex-wrap items-start justify-between gap-3">
        <div className="flex flex-col gap-2">
          <SearchBox
            label="Search customers by code or name"
            placeholder="Search code or name"
            initial={filters.q}
          />
          <StageTabs basePath={orgPath(orgSlug, "/customers")} current={filters.stage} q={filters.q} />
        </div>
        <PhoneLookup organizationId={organizationId} orgSlug={orgSlug} />
      </div>
      <HydrationBoundary state={state}>
        <CustomersTable organizationId={organizationId} orgSlug={orgSlug} filters={filters} />
      </HydrationBoundary>
    </>
  );
}

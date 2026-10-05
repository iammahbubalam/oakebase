import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import { PlusIcon } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { SearchBox } from "@/components/patterns/search-box.client";
import { buttonVariants } from "@/components/ui/button";
import { orgPath } from "@/lib/url/org-path";
import type { SupplierFilters } from "../schemas";
import { SuppliersTable } from "./suppliers-table.client";

export function SuppliersPage({
  organizationId,
  orgSlug,
  filters,
  state,
  canManage,
}: {
  organizationId: string;
  orgSlug: string;
  filters: SupplierFilters;
  state: DehydratedState;
  canManage: boolean;
}) {
  return (
    <>
      <PageHeader
        title="Suppliers"
        description="Vendors, sources and who you buy from."
        actions={
          canManage ? (
            <Link href={orgPath(orgSlug, "/suppliers/new")} className={buttonVariants({ size: "sm" })}>
              <PlusIcon data-icon="inline-start" />
              New supplier
            </Link>
          ) : null
        }
      />
      <div className="mb-4">
        <SearchBox
          label="Search suppliers by code or name"
          placeholder="Search code or name"
          initial={filters.q}
        />
      </div>
      <HydrationBoundary state={state}>
        <SuppliersTable organizationId={organizationId} orgSlug={orgSlug} filters={filters} />
      </HydrationBoundary>
    </>
  );
}

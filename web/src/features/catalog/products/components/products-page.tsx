import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import { PlusIcon } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/patterns/page-header";
import { SearchBox } from "@/components/patterns/search-box.client";
import { buttonVariants } from "@/components/ui/button";
import { orgPath } from "@/lib/url/org-path";
import type { ProductLookups } from "../mappers";
import type { ProductFilters } from "../schemas";
import { ProductsTable } from "./products-table.client";

/** The products list screen (W-027): server-rendered header, search and first page. */
export function ProductsPage({
  organizationId,
  orgSlug,
  filters,
  lookups,
  state,
  canManage,
}: {
  organizationId: string;
  orgSlug: string;
  filters: ProductFilters;
  lookups: ProductLookups;
  state: DehydratedState;
  canManage: boolean;
}) {
  return (
    <>
      <PageHeader
        title="Products"
        description="What you buy, stock and sell."
        actions={
          canManage ? (
            <Link href={orgPath(orgSlug, "/catalog/products/new")} className={buttonVariants({ size: "sm" })}>
              <PlusIcon data-icon="inline-start" />
              New product
            </Link>
          ) : null
        }
      />
      <div className="mb-4">
        <SearchBox
          label="Search products by code or name"
          placeholder="Search code or name"
          initial={filters.q}
        />
      </div>
      <HydrationBoundary state={state}>
        <ProductsTable
          organizationId={organizationId}
          orgSlug={orgSlug}
          filters={filters}
          lookups={lookups}
        />
      </HydrationBoundary>
    </>
  );
}

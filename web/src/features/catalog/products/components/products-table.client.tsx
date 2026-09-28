"use client"; // the list grows in the browser with "Load more"

import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { orgPath } from "@/lib/url/org-path";
import { productsKeys } from "../keys";
import type { ProductLookups } from "../mappers";
import { fetchProductsPage } from "../queries";
import type { ProductFilters } from "../schemas";

/**
 * The products table. Page 1 arrives from the server through the cache (no browser request);
 * "Load more" fetches the next page through the proxy.
 */
export function ProductsTable({
  organizationId,
  orgSlug,
  filters,
  lookups,
}: {
  organizationId: string;
  orgSlug: string;
  filters: ProductFilters;
  lookups: ProductLookups;
}) {
  const list = useCursorList(
    productsKeys.list(organizationId, filters),
    fetchProductsPage(organizationId, filters, lookups),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return (
      <EmptyState title={filters.q ? `No products match “${filters.q}”.` : "No products you can see yet."}>
        {filters.q ? "Try another code or name." : null}
      </EmptyState>
    );
  }

  return (
    <div className="rounded-lg border">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead className="w-40">Code</TableHead>
            <TableHead>Name</TableHead>
            <TableHead className="w-24">Unit</TableHead>
            <TableHead className="w-48">Category</TableHead>
            <TableHead className="w-28">Status</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {list.rows.map((row) => (
            <TableRow key={row.id}>
              <TableCell className="font-mono text-xs">
                <Link
                  href={orgPath(orgSlug, `/catalog/products/${row.id}`)}
                  className="underline-offset-4 hover:underline focus-visible:underline"
                >
                  {row.code}
                </Link>
              </TableCell>
              <TableCell className="font-medium">{row.name}</TableCell>
              <TableCell className="text-muted-foreground">{row.unit}</TableCell>
              <TableCell className="text-muted-foreground">{row.category ?? "—"}</TableCell>
              <TableCell>
                <StatusBadge {...LIFECYCLE_STATUS[row.status]} />
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
      <LoadMoreFooter
        noun="products"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError}
        lastPageSize={list.lastPageSize}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

"use client"; // the list grows with "Load more"

import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { orgPath } from "@/lib/url/org-path";
import { customersKeys } from "../keys";
import { fetchCustomersPage } from "../queries";
import type { CustomerFilters } from "../schemas";
import { CUSTOMER_STAGE, PRICE_CATEGORY } from "../stage";

/** The customers table: page 1 from the server through the cache, more on request. */
export function CustomersTable({
  organizationId,
  orgSlug,
  filters,
}: {
  organizationId: string;
  orgSlug: string;
  filters: CustomerFilters;
}) {
  const list = useCursorList(
    customersKeys.list(organizationId, filters),
    fetchCustomersPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    const filtered = Boolean(filters.q || filters.stage);
    return (
      <EmptyState title={filtered ? "No customers match these filters." : "No customers you can see yet."}>
        {filtered ? "Try another search or stage." : null}
      </EmptyState>
    );
  }

  return (
    <div className="rounded-lg border">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead className="w-36">Code</TableHead>
            <TableHead>Name</TableHead>
            <TableHead className="w-40">Phone</TableHead>
            <TableHead className="w-32">Stage</TableHead>
            <TableHead className="w-40">Price list</TableHead>
            <TableHead className="w-28">Status</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {list.rows.map((row) => (
            <TableRow key={row.id}>
              <TableCell className="font-mono text-xs">
                <Link
                  href={orgPath(orgSlug, `/customers/${row.id}`)}
                  className="underline-offset-4 hover:underline"
                >
                  {row.code}
                </Link>
              </TableCell>
              <TableCell className="font-medium">{row.name}</TableCell>
              <TableCell className="font-mono text-xs text-muted-foreground">{row.phone ?? "—"}</TableCell>
              <TableCell>
                <StatusBadge {...CUSTOMER_STAGE[row.stage]} />
              </TableCell>
              <TableCell className="text-muted-foreground">
                {row.priceCategory ? PRICE_CATEGORY[row.priceCategory] : "—"}
              </TableCell>
              <TableCell>
                <StatusBadge {...LIFECYCLE_STATUS[row.status]} />
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
      <LoadMoreFooter
        noun="customers"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError}
        lastPageSize={list.lastPageSize}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

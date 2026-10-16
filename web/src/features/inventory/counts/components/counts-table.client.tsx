"use client"; // the counts table subscribes to cursor pagination

import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { orgPath } from "@/lib/url/org-path";
import { countsKeys } from "../keys";
import { COUNT_STATUS } from "../mappers";
import { fetchCountsPage } from "../queries";
import type { CountFilters } from "../schemas";

export function CountsTable({
  organizationId,
  orgSlug,
  timeZone,
  filters,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  filters: CountFilters;
}) {
  const list = useCursorList(
    countsKeys.list(organizationId, filters),
    fetchCountsPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    const filtered = Object.values(filters).some(Boolean);
    return (
      <EmptyState title={filtered ? "No counts match these filters." : "No stock counts you can see yet."}>
        {filtered ? null : "Open a count to check a place's shelves against the books."}
      </EmptyState>
    );
  }

  return (
    <div className="space-y-4">
      <div className="overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Count</TableHead>
              <TableHead>Place</TableHead>
              <TableHead className="text-right">Products</TableHead>
              <TableHead>Counted</TableHead>
              <TableHead>Status</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="font-mono text-xs">
                  <Link
                    href={orgPath(orgSlug, `/inventory/counts/${row.id}`)}
                    className="font-medium text-foreground hover:underline"
                  >
                    {row.countNo}
                  </Link>
                </TableCell>
                <TableCell>
                  {row.location.name}{" "}
                  <span className="font-mono text-xs text-muted-foreground">{row.location.code}</span>
                </TableCell>
                <TableCell className="text-right">{row.lineCount}</TableCell>
                <TableCell>
                  <DateTimeText instant={row.occurredAt} timeZone={timeZone} />
                </TableCell>
                <TableCell>
                  <StatusBadge {...COUNT_STATUS[row.status]} />
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
      <LoadMoreFooter
        noun="counts"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

"use client"; // the transfers table subscribes to cursor pagination

import Link from "next/link";
import { ArrowRightIcon } from "lucide-react";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { orgPath } from "@/lib/url/org-path";
import { transfersKeys } from "../keys";
import { TRANSFER_STATUS, placeLabel } from "../mappers";
import { fetchTransfersPage } from "../queries";
import type { TransferFilters } from "../schemas";

export function TransfersTable({
  organizationId,
  orgSlug,
  timeZone,
  filters,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  filters: TransferFilters;
}) {
  const list = useCursorList(
    transfersKeys.list(organizationId, filters),
    fetchTransfersPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    const filtered = Object.values(filters).some(Boolean);
    return (
      <EmptyState title={filtered ? "No transfers match these filters." : "No transfers you can see yet."}>
        {filtered ? null : "Ask for stock to come to a location, or send stock out of one."}
      </EmptyState>
    );
  }

  return (
    <div className="space-y-4">
      <div className="overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Transfer</TableHead>
              <TableHead>From → To</TableHead>
              <TableHead className="text-right">Products</TableHead>
              <TableHead>Date</TableHead>
              <TableHead>Status</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="font-mono text-xs">
                  <Link
                    href={orgPath(orgSlug, `/inventory/transfers/${row.id}`)}
                    className="font-medium text-foreground hover:underline"
                  >
                    {row.transferNo}
                  </Link>
                </TableCell>
                <TableCell>
                  <span className="inline-flex flex-wrap items-center gap-1.5">
                    {placeLabel(row.from)}
                    <ArrowRightIcon className="size-3.5 text-muted-foreground" aria-label="to" />
                    {placeLabel(row.to)}
                  </span>
                </TableCell>
                <TableCell className="text-right">{row.lineCount}</TableCell>
                <TableCell>
                  <DateTimeText instant={row.occurredAt} timeZone={timeZone} />
                </TableCell>
                <TableCell>
                  <StatusBadge {...TRANSFER_STATUS[row.status]} />
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
      <LoadMoreFooter
        noun="transfers"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

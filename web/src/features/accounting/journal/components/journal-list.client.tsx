"use client"; // cursor list with "load more"

import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { MoneyText } from "@/components/patterns/money-text";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { orgPath } from "@/lib/url/org-path";
import { journalKeys } from "../keys";
import { fetchJournalPage } from "../queries";
import type { JournalFilters } from "../schemas";
import { SOURCE_TYPE_LABELS } from "../source-document";

/** Journal entries, newest first, with what each moved. Opening one shows its lines. */
export function JournalList({
  organizationId,
  orgSlug,
  filters,
  currency,
  timeZone,
}: {
  organizationId: string;
  orgSlug: string;
  filters: JournalFilters;
  currency: string | null;
  timeZone: string | null;
}) {
  const list = useCursorList(
    journalKeys.list(organizationId, filters),
    fetchJournalPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return <EmptyState title="No journal entries">No entries match these filters.</EmptyState>;
  }

  return (
    <div className="space-y-4">
      <div className="overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead className="w-32">Entry</TableHead>
              <TableHead className="w-44">Date</TableHead>
              <TableHead className="w-44">From</TableHead>
              <TableHead>Memo</TableHead>
              <TableHead className="text-right">Amount</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="font-mono text-xs">
                  <Link
                    className="font-medium underline"
                    href={orgPath(orgSlug, `/accounting/journal/${row.id}`)}
                  >
                    {row.entryNo}
                  </Link>
                </TableCell>
                <TableCell className="text-muted-foreground">
                  <DateTimeText instant={row.occurredAt} timeZone={timeZone} />
                </TableCell>
                <TableCell className="text-sm">
                  {SOURCE_TYPE_LABELS[row.sourceDocType] ?? row.sourceDocType}
                </TableCell>
                <TableCell className="text-sm text-muted-foreground">{row.memo ?? "—"}</TableCell>
                <TableCell className="text-right">
                  <MoneyText amount={row.total} currency={currency} />
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
      <LoadMoreFooter
        noun="entries"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

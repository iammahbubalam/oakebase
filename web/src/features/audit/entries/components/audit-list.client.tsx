"use client"; // cursor list with "load more"

import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { auditKeys } from "../keys";
import { describeAction } from "../mappers";
import { fetchAuditPage } from "../queries";
import type { AuditFilters } from "../schemas";

/** Who did what, newest first. `actorNames` turns an actor id into a name where the user is known. */
export function AuditList({
  filters,
  timeZone,
  actorNames,
}: {
  filters: AuditFilters;
  timeZone: string | null;
  actorNames: Record<string, string>;
}) {
  const list = useCursorList(auditKeys.list(filters), fetchAuditPage(filters));

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return <EmptyState title="Nothing recorded">No audit entries match these filters.</EmptyState>;
  }

  return (
    <div className="space-y-4">
      <div className="overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead className="w-44">When</TableHead>
              <TableHead>Who</TableHead>
              <TableHead>What</TableHead>
              <TableHead>On</TableHead>
              <TableHead>Reason</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="text-muted-foreground">
                  <DateTimeText instant={row.occurredAt} timeZone={timeZone} />
                </TableCell>
                <TableCell className="text-sm">
                  {row.actorId
                    ? (actorNames[row.actorId] ?? <span className="font-mono text-xs">{row.actorId}</span>)
                    : "System"}
                </TableCell>
                <TableCell>
                  <div className="font-medium">{describeAction(row.action)}</div>
                  <div className="font-mono text-xs text-muted-foreground">{row.action}</div>
                </TableCell>
                <TableCell className="text-sm">
                  {row.entityType}
                  {row.entityId && (
                    <div className="font-mono text-xs text-muted-foreground">{row.entityId}</div>
                  )}
                </TableCell>
                <TableCell className="text-sm text-muted-foreground">{row.reason ?? "—"}</TableCell>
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

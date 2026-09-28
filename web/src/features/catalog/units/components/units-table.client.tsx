"use client"; // the list grows with "Load more" and refreshes after edits

import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { unitsKeys } from "../keys";
import { fetchUnitsPage } from "../queries";
import { EditUnitButton } from "./unit-actions.client";

export function UnitsTable({ organizationId, canManage }: { organizationId: string; canManage: boolean }) {
  const list = useCursorList(unitsKeys.list(), fetchUnitsPage);

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return <EmptyState title="No units of measure yet." />;
  }
  return (
    <div className="rounded-lg border">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead className="w-40">Code</TableHead>
            <TableHead>Name</TableHead>
            <TableHead className="w-28">Status</TableHead>
            {canManage && <TableHead className="w-24 text-right">Actions</TableHead>}
          </TableRow>
        </TableHeader>
        <TableBody>
          {list.rows.map((row) => (
            <TableRow key={row.id}>
              <TableCell className="font-mono text-xs">{row.code}</TableCell>
              <TableCell className="font-medium">{row.name}</TableCell>
              <TableCell>
                <StatusBadge {...LIFECYCLE_STATUS[row.status]} />
              </TableCell>
              {canManage && (
                <TableCell className="text-right">
                  {row.status === "ACTIVE" && <EditUnitButton organizationId={organizationId} unit={row} />}
                </TableCell>
              )}
            </TableRow>
          ))}
        </TableBody>
      </Table>
      <LoadMoreFooter
        noun="units"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError}
        lastPageSize={list.lastPageSize}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

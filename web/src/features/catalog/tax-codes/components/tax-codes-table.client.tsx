"use client"; // the list grows with "Load more" and refreshes after edits

import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { taxCodesKeys } from "../keys";
import { formatRate } from "../mappers";
import { fetchTaxCodesPage } from "../queries";
import { EditTaxCodeButton } from "./tax-code-actions.client";

export function TaxCodesTable({ organizationId, canManage }: { organizationId: string; canManage: boolean }) {
  const list = useCursorList(taxCodesKeys.list(), fetchTaxCodesPage);

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) return <EmptyState title="No tax codes yet." />;
  return (
    <div className="rounded-lg border">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead className="w-40">Code</TableHead>
            <TableHead>Name</TableHead>
            <TableHead className="num w-24">Rate</TableHead>
            <TableHead className="w-40">Prices</TableHead>
            <TableHead className="w-28">Status</TableHead>
            {canManage && <TableHead className="w-24 text-right">Actions</TableHead>}
          </TableRow>
        </TableHeader>
        <TableBody>
          {list.rows.map((row) => (
            <TableRow key={row.id}>
              <TableCell className="font-mono text-xs">{row.code}</TableCell>
              <TableCell className="font-medium">{row.name}</TableCell>
              <TableCell className="num">{formatRate(row.rate)}</TableCell>
              <TableCell className="text-muted-foreground">
                {row.priceInclusive ? "Include the tax" : "Before tax"}
              </TableCell>
              <TableCell>
                <StatusBadge {...LIFECYCLE_STATUS[row.status]} />
              </TableCell>
              {canManage && (
                <TableCell className="text-right">
                  {row.status === "ACTIVE" && (
                    <EditTaxCodeButton organizationId={organizationId} taxCode={row} />
                  )}
                </TableCell>
              )}
            </TableRow>
          ))}
        </TableBody>
      </Table>
      <LoadMoreFooter
        noun="tax codes"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError}
        lastPageSize={list.lastPageSize}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

"use client"; // goods receipts table subscribes to cursor pagination

import Link from "next/link";
import { Badge } from "@/components/ui/badge";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { orgPath } from "@/lib/url/org-path";
import { receiptsKeys } from "../keys";
import { fetchGoodsReceiptsPage } from "../queries";

export function GoodsReceiptsTable({
  organizationId,
  orgSlug,
  filters,
  timeZone,
}: {
  timeZone: string | null;
  organizationId: string;
  orgSlug: string;
  filters?: {
    branchId?: string;
    warehouseId?: string;
    supplierId?: string;
    purchaseOrderId?: string;
    from?: string;
    to?: string;
  };
}) {
  const list = useCursorList(
    receiptsKeys.list(organizationId, filters),
    fetchGoodsReceiptsPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return <EmptyState title="No goods receipts you can see yet." />;
  }

  return (
    <div className="space-y-4">
      <div className="rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>GRN No</TableHead>
              <TableHead>Supplier</TableHead>
              <TableHead>Warehouse</TableHead>
              <TableHead>Items</TableHead>
              <TableHead>Type</TableHead>
              <TableHead>Date</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="font-mono text-xs">
                  <Link
                    href={orgPath(orgSlug, `/purchasing/receipts/${row.id}`)}
                    className="font-medium text-foreground hover:underline"
                  >
                    {row.grnNo}
                  </Link>
                </TableCell>
                <TableCell className="font-medium">{row.supplierName}</TableCell>
                <TableCell>{row.warehouseCode}</TableCell>
                <TableCell>{row.itemCount} line(s)</TableCell>
                <TableCell>
                  {row.isReversal ? (
                    <Badge variant="outline" className="border-destructive/40 text-destructive">
                      Reversal
                    </Badge>
                  ) : (
                    <Badge variant="secondary">Receipt</Badge>
                  )}
                </TableCell>
                <TableCell>
                  <DateTimeText instant={row.occurredAt} timeZone={timeZone} />
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>

      <LoadMoreFooter
        noun="goods receipts"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

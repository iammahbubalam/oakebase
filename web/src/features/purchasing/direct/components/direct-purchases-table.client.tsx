"use client"; // direct purchases table subscribes to cursor pagination

import Link from "next/link";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { orgPath } from "@/lib/url/org-path";
import { INVOICE_PAYMENT_STATUS } from "../../invoices/mappers";
import { directPurchasesKeys } from "../keys";
import { fetchDirectPurchasesPage } from "../queries";

export function DirectPurchasesTable({
  organizationId,
  orgSlug,
  filters,
}: {
  organizationId: string;
  orgSlug: string;
  filters?: { supplierId?: string; warehouseId?: string; from?: string; to?: string };
}) {
  const list = useCursorList(
    directPurchasesKeys.list(organizationId, filters),
    fetchDirectPurchasesPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return <EmptyState title="No direct purchases you can see yet." />;
  }

  return (
    <div className="space-y-4">
      <div className="rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Reference No</TableHead>
              <TableHead>Supplier</TableHead>
              <TableHead>Warehouse</TableHead>
              <TableHead>Total Amount</TableHead>
              <TableHead>Outstanding</TableHead>
              <TableHead>Payment Status</TableHead>
              <TableHead>Date</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="font-mono text-xs">
                  <Link
                    href={orgPath(orgSlug, `/purchasing/direct/${row.id}`)}
                    className="font-medium text-foreground hover:underline"
                  >
                    {row.referenceNo}
                  </Link>
                </TableCell>
                <TableCell className="font-medium">{row.supplierName}</TableCell>
                <TableCell>{row.warehouseCode}</TableCell>
                <TableCell>{row.totalAmount}</TableCell>
                <TableCell className="font-semibold">{row.amountOutstanding}</TableCell>
                <TableCell>
                  <StatusBadge {...INVOICE_PAYMENT_STATUS[row.paymentStatus]} />
                </TableCell>
                <TableCell>{row.occurredAt}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>

      <LoadMoreFooter
        noun="direct purchases"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

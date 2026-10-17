"use client"; // purchase orders table subscribes to cursor pagination

import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { MoneyText } from "@/components/patterns/money-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { orgPath } from "@/lib/url/org-path";
import { purchasingKeys } from "../keys";
import { PO_STATUS, type POStatus } from "../mappers";
import { fetchPurchaseOrdersPage } from "../queries";

export function PurchaseOrdersTable({
  organizationId,
  orgSlug,
  filters,
  currency,
  timeZone,
}: {
  currency: string | null;
  timeZone: string | null;
  organizationId: string;
  orgSlug: string;
  filters?: { status?: POStatus; q?: string; supplierId?: string };
}) {
  const list = useCursorList(
    purchasingKeys.list(organizationId, filters),
    fetchPurchaseOrdersPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return <EmptyState title="No purchase orders you can see yet." />;
  }

  return (
    <div className="space-y-4">
      <div className="rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>PO Code</TableHead>
              <TableHead>Supplier</TableHead>
              <TableHead>Order Date</TableHead>
              <TableHead>Total Amount</TableHead>
              <TableHead>Status</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="font-mono text-xs">
                  <Link
                    href={orgPath(orgSlug, `/purchasing/orders/${row.id}`)}
                    className="font-medium text-foreground hover:underline"
                  >
                    {row.code}
                  </Link>
                </TableCell>
                <TableCell className="font-medium">{row.supplierName}</TableCell>
                <TableCell>
                  <DateTimeText instant={row.orderDate} timeZone={timeZone} />
                </TableCell>
                <TableCell>
                  <MoneyText amount={row.totalAmount} currency={currency} />
                </TableCell>
                <TableCell>
                  <StatusBadge {...PO_STATUS[row.status]} />
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>

      <LoadMoreFooter
        noun="purchase orders"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

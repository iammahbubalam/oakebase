"use client"; // sales orders table subscribes to cursor pagination

import Link from "next/link";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { orgPath } from "@/lib/url/org-path";
import { salesOrdersKeys } from "../keys";
import { SO_STATUS } from "../mappers";
import { fetchSalesOrdersPage } from "../queries";
import type { SalesOrderFilters } from "../schemas";

export function SalesOrdersTable({
  organizationId,
  orgSlug,
  filters,
}: {
  organizationId: string;
  orgSlug: string;
  filters?: SalesOrderFilters;
}) {
  const list = useCursorList(
    salesOrdersKeys.list(organizationId, filters as Record<string, string | undefined>),
    fetchSalesOrdersPage(organizationId, filters),
  );

  return (
    <div className="space-y-4">
      <div className="rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Order No</TableHead>
              <TableHead>Customer</TableHead>
              <TableHead>Warehouse</TableHead>
              <TableHead>Total Amount</TableHead>
              <TableHead>Status</TableHead>
              <TableHead>Order Date</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="font-mono text-xs">
                  <Link
                    href={orgPath(orgSlug, `/sales/orders/${row.id}`)}
                    className="font-medium text-foreground hover:underline"
                  >
                    {row.orderNo}
                  </Link>
                </TableCell>
                <TableCell className="font-medium">{row.customerName}</TableCell>
                <TableCell>{row.warehouseCode}</TableCell>
                <TableCell className="font-semibold">{row.totalAmount}</TableCell>
                <TableCell>
                  <StatusBadge {...SO_STATUS[row.status]} />
                </TableCell>
                <TableCell>{row.occurredAt.slice(0, 10)}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>

      <LoadMoreFooter
        noun="sales orders"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

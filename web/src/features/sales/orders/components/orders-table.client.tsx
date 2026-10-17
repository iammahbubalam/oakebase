"use client"; // sales orders table subscribes to cursor pagination

import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { MoneyText } from "@/components/patterns/money-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { formatCalendarDate } from "@/domain/datetime";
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
  currency,
  timeZone,
}: {
  currency: string | null;
  timeZone: string | null;
  organizationId: string;
  orgSlug: string;
  filters?: SalesOrderFilters;
}) {
  const list = useCursorList(
    salesOrdersKeys.list(organizationId, filters),
    fetchSalesOrdersPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    const filtered = Boolean(filters && Object.values(filters).some(Boolean));
    return (
      <EmptyState
        title={filtered ? "No sales orders match these filters." : "No sales orders you can see yet."}
      />
    );
  }

  return (
    <div className="space-y-4">
      <div className="rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Order No</TableHead>
              <TableHead>Customer</TableHead>
              <TableHead>Place</TableHead>
              <TableHead>Total Amount</TableHead>
              <TableHead>Status</TableHead>
              <TableHead>Order Date</TableHead>
              <TableHead>Delivery day</TableHead>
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
                <TableCell>{row.locationCode}</TableCell>
                <TableCell className="font-semibold">
                  <MoneyText amount={row.totalAmount} currency={currency} />
                </TableCell>
                <TableCell>
                  <StatusBadge {...SO_STATUS[row.status]} />
                </TableCell>
                <TableCell>
                  <DateTimeText instant={row.occurredAt} timeZone={timeZone} />
                </TableCell>
                <TableCell className="text-muted-foreground">
                  {row.scheduledFor ? formatCalendarDate(row.scheduledFor) : "—"}
                </TableCell>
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

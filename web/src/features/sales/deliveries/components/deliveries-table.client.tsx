"use client"; // the deliveries table subscribes to cursor pagination

import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { Badge } from "@/components/ui/badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { orgPath } from "@/lib/url/org-path";
import { deliveriesKeys } from "../keys";
import { fetchDeliveriesPage } from "../queries";
import type { DeliveryFilters } from "../schemas";

export function DeliveriesTable({
  organizationId,
  orgSlug,
  timeZone,
  filters,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  filters: DeliveryFilters;
}) {
  const list = useCursorList(
    deliveriesKeys.list(organizationId, filters),
    fetchDeliveriesPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    const filtered = Object.values(filters).some(Boolean);
    return (
      <EmptyState title={filtered ? "No deliveries match these filters." : "No deliveries you can see yet."}>
        {filtered ? null : "Deliver goods from a confirmed sales order."}
      </EmptyState>
    );
  }

  return (
    <div className="space-y-4">
      <div className="overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Delivery</TableHead>
              <TableHead>Customer</TableHead>
              <TableHead>Warehouse</TableHead>
              <TableHead className="text-right">Lines</TableHead>
              <TableHead>Date</TableHead>
              <TableHead>Type</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="font-mono text-xs">
                  <Link
                    href={orgPath(orgSlug, `/sales/deliveries/${row.id}`)}
                    className="font-medium text-foreground hover:underline"
                  >
                    {row.deliveryNo}
                  </Link>
                </TableCell>
                <TableCell className="font-medium">{row.customerName}</TableCell>
                <TableCell>{row.warehouseCode}</TableCell>
                <TableCell className="text-right">{row.itemCount}</TableCell>
                <TableCell>
                  <DateTimeText instant={row.occurredAt} timeZone={timeZone} />
                </TableCell>
                <TableCell>
                  {row.isReversal ? (
                    <Badge variant="outline" className="border-destructive/40 text-destructive">
                      Reversal
                    </Badge>
                  ) : (
                    <Badge variant="secondary">Delivery</Badge>
                  )}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
      <LoadMoreFooter
        noun="deliveries"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

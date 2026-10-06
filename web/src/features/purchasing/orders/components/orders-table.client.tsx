"use client"; // purchase orders table subscribes to cursor pagination

import Link from "next/link";
import { useSearchParams } from "next/navigation";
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
}: {
  organizationId: string;
  orgSlug: string;
}) {
  const searchParams = useSearchParams();
  const statusParam = searchParams.get("status") ?? undefined;
  const status = statusParam as POStatus | undefined;
  const list = useCursorList(
    purchasingKeys.list(organizationId, status),
    fetchPurchaseOrdersPage(organizationId, status),
  );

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
                <TableCell>{row.orderDate}</TableCell>
                <TableCell>{row.totalAmount}</TableCell>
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

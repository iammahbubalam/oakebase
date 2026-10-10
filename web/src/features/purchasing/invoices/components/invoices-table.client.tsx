"use client"; // supplier invoices table subscribes to cursor pagination

import Link from "next/link";
import { MoneyText } from "@/components/patterns/money-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { orgPath } from "@/lib/url/org-path";
import { invoicesKeys } from "../keys";
import { INVOICE_PAYMENT_STATUS } from "../mappers";
import { fetchSupplierInvoicesPage } from "../queries";

export function SupplierInvoicesTable({
  organizationId,
  orgSlug,
  filters,
  currency,
}: {
  currency: string | null;
  organizationId: string;
  orgSlug: string;
  filters?: { supplierId?: string; branchId?: string; from?: string; to?: string };
}) {
  const list = useCursorList(
    invoicesKeys.list(organizationId, filters),
    fetchSupplierInvoicesPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return <EmptyState title="No supplier invoices you can see yet." />;
  }

  return (
    <div className="space-y-4">
      <div className="rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Invoice No</TableHead>
              <TableHead>Supplier Invoice No</TableHead>
              <TableHead>Supplier</TableHead>
              <TableHead>Invoice Date</TableHead>
              <TableHead>Due Date</TableHead>
              <TableHead>Total</TableHead>
              <TableHead>Outstanding</TableHead>
              <TableHead>Status</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="font-mono text-xs">
                  <Link
                    href={orgPath(orgSlug, `/purchasing/invoices/${row.id}`)}
                    className="font-medium text-foreground hover:underline"
                  >
                    {row.invoiceNo}
                  </Link>
                </TableCell>
                <TableCell className="font-medium">{row.supplierInvoiceNo}</TableCell>
                <TableCell>{row.supplierName}</TableCell>
                <TableCell>{row.invoiceDate}</TableCell>
                <TableCell>{row.dueDate}</TableCell>
                <TableCell>
                  <MoneyText amount={row.totalAmount} currency={currency} />
                </TableCell>
                <TableCell className="font-semibold">
                  <MoneyText amount={row.amountOutstanding} currency={currency} />
                </TableCell>
                <TableCell>
                  <StatusBadge {...INVOICE_PAYMENT_STATUS[row.paymentStatus]} />
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>

      <LoadMoreFooter
        noun="supplier invoices"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

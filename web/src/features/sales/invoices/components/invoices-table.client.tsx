"use client"; // the invoices table subscribes to cursor pagination

import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { MoneyText } from "@/components/patterns/money-text";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { orgPath } from "@/lib/url/org-path";
import { salesInvoicesKeys } from "../keys";
import { SALES_PAYMENT_STATUS } from "../mappers";
import { fetchSalesInvoicesPage } from "../queries";
import type { SalesInvoiceFilters } from "../schemas";

export function SalesInvoicesTable({
  organizationId,
  orgSlug,
  currency,
  timeZone,
  filters,
}: {
  organizationId: string;
  orgSlug: string;
  currency: string | null;
  timeZone: string | null;
  filters: SalesInvoiceFilters;
}) {
  const list = useCursorList(
    salesInvoicesKeys.list(organizationId, filters),
    fetchSalesInvoicesPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    const filtered = Object.values(filters).some(Boolean);
    return (
      <EmptyState title={filtered ? "No invoices match these filters." : "No sales invoices yet."}>
        {filtered ? null : "Invoice a delivery from its page."}
      </EmptyState>
    );
  }

  return (
    <div className="space-y-4">
      <div className="overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Invoice</TableHead>
              <TableHead>Customer</TableHead>
              <TableHead>Date</TableHead>
              <TableHead className="text-right">Total</TableHead>
              <TableHead className="text-right">Outstanding</TableHead>
              <TableHead>Status</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="font-mono text-xs">
                  <Link
                    href={orgPath(orgSlug, `/sales/invoices/${row.id}`)}
                    className="font-medium text-foreground hover:underline"
                  >
                    {row.invoiceNo}
                  </Link>
                </TableCell>
                <TableCell className="font-medium">{row.customerName}</TableCell>
                <TableCell>
                  <DateTimeText instant={row.occurredAt} timeZone={timeZone} />
                </TableCell>
                <TableCell className="text-right">
                  <MoneyText amount={row.totalAmount} currency={currency} />
                </TableCell>
                <TableCell className="text-right font-semibold">
                  <MoneyText amount={row.amountOutstanding} currency={currency} />
                </TableCell>
                <TableCell>
                  <StatusBadge {...SALES_PAYMENT_STATUS[row.paymentStatus]} />
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
      <LoadMoreFooter
        noun="sales invoices"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

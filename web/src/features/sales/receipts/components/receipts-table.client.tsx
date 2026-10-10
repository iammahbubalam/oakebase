"use client"; // the receipts table subscribes to cursor pagination

import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { MoneyText } from "@/components/patterns/money-text";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { orgPath } from "@/lib/url/org-path";
import { customerReceiptsKeys } from "../keys";
import { RECEIPT_METHOD_LABELS } from "../mappers";
import { fetchCustomerReceiptsPage } from "../queries";
import type { CustomerReceiptFilters } from "../schemas";

export function CustomerReceiptsTable({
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
  filters: CustomerReceiptFilters;
}) {
  const list = useCursorList(
    customerReceiptsKeys.list(organizationId, filters),
    fetchCustomerReceiptsPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    const filtered = Object.values(filters).some(Boolean);
    return (
      <EmptyState title={filtered ? "No receipts match these filters." : "No customer receipts yet."}>
        {filtered ? null : "Record a receipt from an invoice."}
      </EmptyState>
    );
  }

  return (
    <div className="space-y-4">
      <div className="overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Receipt</TableHead>
              <TableHead>Customer</TableHead>
              <TableHead className="text-right">Amount</TableHead>
              <TableHead>Method</TableHead>
              <TableHead>Reference</TableHead>
              <TableHead>Date</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="font-mono text-xs">
                  <Link
                    href={orgPath(orgSlug, `/sales/receipts/${row.id}`)}
                    className="font-medium text-foreground hover:underline"
                  >
                    {row.receiptNo}
                  </Link>
                </TableCell>
                <TableCell className="font-medium">{row.customerName}</TableCell>
                <TableCell className="text-right font-semibold">
                  <MoneyText amount={row.amount} currency={currency} />
                </TableCell>
                <TableCell>{RECEIPT_METHOD_LABELS[row.paymentMethod]}</TableCell>
                <TableCell className="font-mono text-xs text-muted-foreground">
                  {row.reference ?? "—"}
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
        noun="customer receipts"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

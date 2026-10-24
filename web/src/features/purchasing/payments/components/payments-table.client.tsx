"use client"; // supplier payments table subscribes to cursor pagination

import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { MoneyText } from "@/components/patterns/money-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { orgPath } from "@/lib/url/org-path";
import { paymentsKeys } from "../keys";
import { PAID_DOCUMENT_LABELS } from "../mappers";
import { fetchSupplierPaymentsPage } from "../queries";

export function SupplierPaymentsTable({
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
  filters?: { supplierId?: string; from?: string; to?: string };
}) {
  const list = useCursorList(
    paymentsKeys.list(organizationId, filters),
    fetchSupplierPaymentsPage(organizationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return <EmptyState title="No supplier payments you can see yet." />;
  }

  return (
    <div className="space-y-4">
      <div className="rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Payment No</TableHead>
              <TableHead>Supplier</TableHead>
              <TableHead>Amount</TableHead>
              <TableHead>Method</TableHead>
              <TableHead>Reference</TableHead>
              <TableHead>Document Type</TableHead>
              <TableHead>Date</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="font-mono text-xs">
                  <Link
                    href={orgPath(orgSlug, `/purchasing/payments/${row.id}`)}
                    className="font-medium text-foreground hover:underline"
                  >
                    {row.paymentNo}
                  </Link>
                </TableCell>
                <TableCell className="font-medium">{row.supplierName}</TableCell>
                <TableCell className="font-semibold">
                  <MoneyText amount={row.amount} currency={currency} />
                </TableCell>
                <TableCell>{row.paymentMethodLabel}</TableCell>
                <TableCell className="text-muted-foreground">{row.reference ?? "—"}</TableCell>
                <TableCell>
                  {row.paidDocumentType ? PAID_DOCUMENT_LABELS[row.paidDocumentType] : "—"}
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
        noun="supplier payments"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

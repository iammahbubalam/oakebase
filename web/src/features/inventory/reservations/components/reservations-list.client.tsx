"use client"; // cursor list with "load more"

import { ProductName } from "@/features/catalog";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { ErrorState } from "@/components/patterns/error-state.client";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { formatQuantity } from "@/domain/quantity";
import { SOURCE_DOC_LABELS, sourceDocumentHref } from "../../source-document";
import { reservationsKeys } from "../keys";
import { RESERVATION_STATUS } from "../mappers";
import { fetchReservationsPage } from "../queries";
import type { ReservationFilters } from "../schemas";

/** Stock set aside for sales orders: how much was reserved, how much was delivered, how much is still held. */
export function ReservationsList({
  organizationId,
  orgSlug,
  locationId,
  filters,
  timeZone,
}: {
  organizationId: string;
  orgSlug: string;
  locationId: string;
  filters: ReservationFilters;
  timeZone: string | null;
  /** product id → "CODE — name", for the products the user may read (an id alone says nothing). */
}) {
  const list = useCursorList(
    reservationsKeys.list(organizationId, locationId, filters),
    fetchReservationsPage(locationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;
  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return (
      <EmptyState title="No reservations">
        Nothing is reserved at this place for these filters. Confirming a sales order reserves its stock.
      </EmptyState>
    );
  }

  return (
    <div className="space-y-4">
      <div className="overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Product</TableHead>
              <TableHead className="text-right">Reserved</TableHead>
              <TableHead className="text-right">Delivered</TableHead>
              <TableHead className="text-right">Still held</TableHead>
              <TableHead>For</TableHead>
              <TableHead>Holds until</TableHead>
              <TableHead className="w-28">Status</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => {
              const href = sourceDocumentHref(orgSlug, row.sourceDocType, row.sourceDocId);
              const label = SOURCE_DOC_LABELS[row.sourceDocType] ?? row.sourceDocType;
              return (
                <TableRow key={row.id}>
                  <TableCell className="font-medium">
                    <ProductName organizationId={organizationId} productId={row.productId} />
                  </TableCell>
                  <TableCell className="text-right tabular-nums">{formatQuantity(row.quantity)}</TableCell>
                  <TableCell className="text-right tabular-nums">
                    {formatQuantity(row.quantityConsumed)}
                  </TableCell>
                  <TableCell className="text-right font-medium tabular-nums">
                    {row.status === "ACTIVE" ? formatQuantity(row.remaining) : "—"}
                  </TableCell>
                  <TableCell className="text-xs">
                    {href ? (
                      <Link className="underline" href={href}>
                        {label}
                      </Link>
                    ) : (
                      label
                    )}
                  </TableCell>
                  <TableCell className="text-muted-foreground">
                    <DateTimeText instant={row.expiresAt} timeZone={timeZone} />
                  </TableCell>
                  <TableCell>
                    <StatusBadge {...RESERVATION_STATUS[row.status]} />
                  </TableCell>
                </TableRow>
              );
            })}
          </TableBody>
        </Table>
      </div>
      <LoadMoreFooter
        noun="reservations"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

"use client";

import { ErrorState } from "@/components/patterns/error-state.client";
import Link from "next/link";
import { DateTimeText } from "@/components/patterns/datetime-text";
import { EmptyState } from "@/components/patterns/empty-state";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { formatQuantity } from "@/domain/quantity";
import { REASON_LABELS } from "../../adjustments/mappers";
import { SOURCE_DOC_LABELS, sourceDocumentHref } from "../../source-document";
import { movementsKeys } from "../keys";
import { orgUnitLabel } from "../mappers";
import { fetchMovementsPage } from "../queries";
import type { MovementFilters } from "../schemas";

export interface MovementsListProps {
  organizationId: string;
  orgSlug: string;
  locationId: string;
  filters: MovementFilters;
  timeZone: string | null;
  /** Names of the org units the person may read, by id. Empty: the column is left out rather than showing ids. */
  orgUnitNames?: Readonly<Record<string, string>>;
}

export function MovementsList({
  organizationId,
  orgSlug,
  locationId,
  filters,
  timeZone,
  orgUnitNames = {},
}: MovementsListProps) {
  const showUnits = Object.keys(orgUnitNames).length > 0;
  const list = useCursorList(
    movementsKeys.list(organizationId, locationId, filters),
    fetchMovementsPage(organizationId, locationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;

  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return (
      <EmptyState title="No movements found">
        No stock movements match the selected place and filters.
      </EmptyState>
    );
  }

  return (
    <div className="space-y-4">
      <div className="rounded-lg border">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead className="w-44">Occurred at</TableHead>
              <TableHead className="w-64">Product</TableHead>
              <TableHead className="w-36">Movement</TableHead>
              <TableHead className="w-36">Reason</TableHead>
              <TableHead className="text-right">Quantity</TableHead>
              {showUnits && <TableHead className="w-40">Org unit</TableHead>}
              <TableHead>Source doc</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={row.id}>
                <TableCell className="text-muted-foreground">
                  <DateTimeText instant={row.occurredAt} timeZone={timeZone} />
                </TableCell>
                <TableCell>
                  <div className="font-medium text-foreground">{row.productName}</div>
                  <div className="font-mono text-xs text-muted-foreground">{row.productCode}</div>
                </TableCell>
                <TableCell className="font-mono text-xs text-muted-foreground">{row.movementType}</TableCell>
                <TableCell className="text-sm">
                  {row.reasonCode ? (REASON_LABELS[row.reasonCode] ?? row.reasonCode) : "—"}
                </TableCell>
                <TableCell className="text-right font-medium tabular-nums">
                  {formatQuantity(row.quantity, row.baseUomCode)}
                </TableCell>
                {showUnits && (
                  <TableCell className="text-sm text-muted-foreground">
                    {orgUnitLabel(row, orgUnitNames)}
                  </TableCell>
                )}
                <TableCell className="text-xs">
                  {sourceDocumentHref(orgSlug, row.sourceDocType, row.sourceDocId) ? (
                    <Link
                      className="underline"
                      href={sourceDocumentHref(orgSlug, row.sourceDocType, row.sourceDocId)!}
                    >
                      {SOURCE_DOC_LABELS[row.sourceDocType] ?? row.sourceDocType}
                    </Link>
                  ) : (
                    <span className="text-muted-foreground">
                      {SOURCE_DOC_LABELS[row.sourceDocType] ?? row.sourceDocType}
                    </span>
                  )}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
      <LoadMoreFooter
        noun="movements"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

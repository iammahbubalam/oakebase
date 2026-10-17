"use client";

import { ErrorState } from "@/components/patterns/error-state.client";
import { EmptyState } from "@/components/patterns/empty-state";
import { LoadMoreFooter } from "@/components/patterns/load-more-footer.client";
import { MoneyText } from "@/components/patterns/money-text";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useCursorList } from "@/data/query/cursor-list";
import { formatQuantity } from "@/domain/quantity";
import { stocksKeys } from "../keys";
import { fetchStockBalancesPage } from "../queries";
import type { StockFilters } from "../schemas";

export interface StockBalancesListProps {
  organizationId: string;
  locationId: string;
  filters: StockFilters;
  currency: string | null;
}

export function StockBalancesList({ organizationId, locationId, filters, currency }: StockBalancesListProps) {
  const list = useCursorList(
    stocksKeys.list(organizationId, locationId, filters),
    fetchStockBalancesPage(organizationId, locationId, filters),
  );

  if (list.error) return <ErrorState error={list.error} />;

  if (!list.isLoadingFirstPage && list.rows.length === 0) {
    return (
      <EmptyState title="No stock balances found">
        {filters.includeEmpty
          ? "No products recorded at this place."
          : "No items currently on hand. Check 'Show zero balances' to see all products."}
      </EmptyState>
    );
  }

  return (
    <div className="space-y-4">
      <div className="rounded-lg border">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead className="w-64">Product</TableHead>
              <TableHead className="w-40">Batch</TableHead>
              <TableHead className="text-right">On hand</TableHead>
              <TableHead className="text-right">Reserved</TableHead>
              <TableHead className="text-right">Available</TableHead>
              <TableHead className="text-right">Avg unit cost</TableHead>
              <TableHead className="text-right">Total value</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {list.rows.map((row) => (
              <TableRow key={`${row.locationId}-${row.productId}-${row.batchId || "no-batch"}`}>
                <TableCell>
                  <div className="font-medium text-foreground">{row.productName}</div>
                  <div className="font-mono text-xs text-muted-foreground">{row.productCode}</div>
                </TableCell>
                <TableCell className="font-mono text-xs">
                  {row.batchNo ?? (row.batchId ? "Batch recorded" : "—")}
                </TableCell>
                <TableCell className="text-right tabular-nums font-medium">
                  {formatQuantity(row.quantityOnHand, row.baseUomCode)}
                </TableCell>
                <TableCell className="text-right tabular-nums text-muted-foreground">
                  {formatQuantity(row.quantityReserved, row.baseUomCode)}
                </TableCell>
                <TableCell className="text-right tabular-nums font-semibold text-foreground">
                  {formatQuantity(row.availableQty, row.baseUomCode)}
                </TableCell>
                <TableCell className="text-right">
                  <MoneyText amount={row.unitCost} currency={currency} />
                </TableCell>
                <TableCell className="text-right font-medium">
                  {row.totalValue ? <MoneyText amount={row.totalValue} currency={currency} /> : "—"}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
      <LoadMoreFooter
        noun="balances"
        hasMore={list.hasMore}
        isLoading={list.isLoadingMore}
        error={list.loadMoreError ?? null}
        lastPageSize={list.lastPageSize ?? 0}
        onLoadMore={() => void list.loadMore()}
      />
    </div>
  );
}

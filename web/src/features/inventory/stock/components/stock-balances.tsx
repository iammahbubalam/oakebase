import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { StockBalancesList } from "./stock-balances-list.client";
import type { StockFilters } from "../schemas";

export interface StockBalancesProps {
  organizationId: string;
  warehouseId: string;
  filters: StockFilters;
  state: DehydratedState;
}

export function StockBalances({
  organizationId,
  warehouseId,
  filters,
  state,
}: StockBalancesProps) {
  return (
    <Card>
      <CardHeader>
        <CardTitle>Stock on Hand</CardTitle>
      </CardHeader>
      <CardContent>
        <HydrationBoundary state={state}>
          <StockBalancesList
            organizationId={organizationId}
            warehouseId={warehouseId}
            filters={filters}
          />
        </HydrationBoundary>
      </CardContent>
    </Card>
  );
}

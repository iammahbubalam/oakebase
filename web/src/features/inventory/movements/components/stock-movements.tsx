import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { MovementsList } from "./movements-list.client";
import type { MovementFilters } from "../schemas";

export interface StockMovementsProps {
  organizationId: string;
  warehouseId: string;
  filters: MovementFilters;
  state: DehydratedState;
}

export function StockMovements({ organizationId, warehouseId, filters, state }: StockMovementsProps) {
  return (
    <Card>
      <CardHeader>
        <CardTitle>Movement ledger</CardTitle>
      </CardHeader>
      <CardContent>
        <HydrationBoundary state={state}>
          <MovementsList organizationId={organizationId} warehouseId={warehouseId} filters={filters} />
        </HydrationBoundary>
      </CardContent>
    </Card>
  );
}

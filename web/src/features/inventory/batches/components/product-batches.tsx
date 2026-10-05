import { HydrationBoundary, type DehydratedState } from "@tanstack/react-query";
import { Card, CardAction, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { AddBatchButton } from "./batch-actions.client";
import { BatchesList } from "./batches-list.client";

export interface ProductBatchesProps {
  organizationId: string;
  productId: string;
  state: DehydratedState;
  canAdjust: boolean;
}

export function ProductBatches({ organizationId, productId, state, canAdjust }: ProductBatchesProps) {
  return (
    <Card>
      <CardHeader>
        <CardTitle>Batches</CardTitle>
        {canAdjust && (
          <CardAction>
            <AddBatchButton organizationId={organizationId} productId={productId} />
          </CardAction>
        )}
      </CardHeader>
      <CardContent>
        <HydrationBoundary state={state}>
          <BatchesList organizationId={organizationId} productId={productId} canAdjust={canAdjust} />
        </HydrationBoundary>
      </CardContent>
    </Card>
  );
}

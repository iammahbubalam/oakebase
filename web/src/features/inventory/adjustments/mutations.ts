import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { batchesKeys } from "../batches/keys";
import { adjustmentsKeys } from "./keys";
import { toAdjustStockRequest, type AdjustmentFormValues } from "./schemas";

export function useCreateAdjustment(organizationId: string, timeZone: string | null) {
  return useApiMutation({
    call: (values: AdjustmentFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/inventory/adjustments", {
          params: {
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: toAdjustStockRequest(values, timeZone),
        }),
      ),
    invalidates: () => [adjustmentsKeys.all(organizationId), batchesKeys.all(organizationId)],
    refresh: true,
  });
}

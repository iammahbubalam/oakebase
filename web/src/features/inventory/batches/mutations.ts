import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { batchesKeys } from "./keys";
import { toCreateBatchRequest, type BatchFormValues } from "./schemas";

export function useCreateBatch(organizationId: string, productId: string) {
  return useApiMutation({
    call: (values: BatchFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/inventory/batches", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: toCreateBatchRequest(values, productId),
        }),
      ),
    invalidates: () => [batchesKeys.all(organizationId)],
    refresh: true,
  });
}

export function useSetBatchStatus(organizationId: string, productId: string, batchId: string) {
  return useApiMutation({
    call: (to: "block" | "activate") =>
      unwrap(
        to === "block"
          ? api.POST("/api/v1/inventory/batches/{id}/block", {
              params: { path: { id: batchId } },
            })
          : api.POST("/api/v1/inventory/batches/{id}/activate", {
              params: { path: { id: batchId } },
            }),
      ),
    invalidates: () => [batchesKeys.all(organizationId)],
    refresh: true,
  });
}

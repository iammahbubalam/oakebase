import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { purchasingKeys } from "./keys";
import { toCreatePurchaseOrderRequest, type PurchaseOrderFormValues } from "./schemas";

export function useCreatePurchaseOrder(organizationId: string, timeZone: string | null) {
  return useApiMutation({
    call: (values: PurchaseOrderFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/purchase-orders", {
          params: { query: { organizationId } },
          headers: { "Idempotency-Key": idempotencyKey },
          body: toCreatePurchaseOrderRequest(values, organizationId, timeZone),
        }),
      ),
    invalidates: () => [purchasingKeys.all(organizationId)],
    refresh: true,
  });
}

export function useApprovePurchaseOrder(organizationId: string, id: string) {
  return useApiMutation({
    call: (_: void, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/purchase-orders/{id}/approve", {
          params: { path: { id }, query: { organizationId } },
          headers: { "Idempotency-Key": idempotencyKey },
        }),
      ),
    invalidates: () => [purchasingKeys.all(organizationId), purchasingKeys.detail(organizationId, id)],
    refresh: true,
  });
}

export function useCancelPurchaseOrder(organizationId: string, id: string) {
  return useApiMutation({
    call: (_: void, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/purchase-orders/{id}/cancel", {
          params: {
            path: { id },
            query: { organizationId },
          },
          headers: { "Idempotency-Key": idempotencyKey },
        }),
      ),
    invalidates: () => [purchasingKeys.all(organizationId), purchasingKeys.detail(organizationId, id)],
    refresh: true,
  });
}

export function useClosePurchaseOrder(organizationId: string, id: string) {
  return useApiMutation({
    call: (_: void, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/purchase-orders/{id}/close", {
          params: {
            path: { id },
            query: { organizationId },
          },
          headers: { "Idempotency-Key": idempotencyKey },
        }),
      ),
    invalidates: () => [purchasingKeys.all(organizationId), purchasingKeys.detail(organizationId, id)],
    refresh: true,
  });
}

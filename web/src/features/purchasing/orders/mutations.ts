import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import type { PurchaseOrderCommand } from "./commands";
import { purchasingKeys } from "./keys";
import { toCreatePurchaseOrderRequest, type PurchaseOrderFormValues } from "./schemas";

export function useCreatePurchaseOrder(
  organizationId: string,
  timeZone: string | null,
  uomOf: (productId: string) => string,
) {
  return useApiMutation({
    call: (values: PurchaseOrderFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/purchase-orders", {
          params: {
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: toCreatePurchaseOrderRequest(values, organizationId, timeZone, uomOf),
        }),
      ),
    invalidates: () => [purchasingKeys.all(organizationId)],
    refresh: true,
  });
}

const COMMAND_PATHS = {
  approve: "/api/v1/purchase-orders/{id}/approve",
  cancel: "/api/v1/purchase-orders/{id}/cancel",
  close: "/api/v1/purchase-orders/{id}/close",
} as const satisfies Record<PurchaseOrderCommand, string>;

/**
 * Approve, cancel or close one order. Through `unwrap`, so a refusal is thrown and shown (never reported
 * as success); one intent key per press; the page refreshes to show the new status.
 */
export function usePurchaseOrderCommand(organizationId: string, id: string) {
  return useApiMutation({
    call: (command: PurchaseOrderCommand, { idempotencyKey }) =>
      unwrap(
        api.POST(COMMAND_PATHS[command], {
          params: { path: { id }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      ),
    invalidates: () => [purchasingKeys.all(organizationId), purchasingKeys.detail(organizationId, id)],
    refresh: true,
  });
}

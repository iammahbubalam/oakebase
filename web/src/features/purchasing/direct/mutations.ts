import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { directPurchasesKeys } from "./keys";
import { toRecordDirectPurchaseRequest, type DirectPurchaseFormValues } from "./schemas";

export function useCreateDirectPurchase(
  organizationId: string,
  timeZone: string | null,
  products: Parameters<typeof toRecordDirectPurchaseRequest>[3],
) {
  return useApiMutation({
    call: (values: DirectPurchaseFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/direct-purchases", {
          params: {
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: toRecordDirectPurchaseRequest(values, organizationId, timeZone, products),
        }),
      ),
    invalidates: () => [directPurchasesKeys.all(organizationId)],
    refresh: true,
  });
}

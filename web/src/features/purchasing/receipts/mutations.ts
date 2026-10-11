import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { purchasingKeys } from "../orders/keys";
import { receiptsKeys } from "./keys";
import type { EveryField } from "@/data/forms/fields";
import type { components } from "@/generated/schema";

type ReceiveGoodsRequest = components["schemas"]["ReceiveGoodsRequest"];
type ReverseGoodsRequest = components["schemas"]["ReverseGoodsReceiptRequest"];

export function useCreateGoodsReceipt(organizationId: string) {
  return useApiMutation({
    call: (body: EveryField<ReceiveGoodsRequest>, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/goods-receipts", {
          params: {
            header: { "Idempotency-Key": idempotencyKey },
          },
          body,
        }),
      ),
    // Receiving moves the order to Partially received / Received, so its cached list is stale too.
    invalidates: () => [receiptsKeys.all(organizationId), purchasingKeys.all(organizationId)],
    refresh: true,
  });
}

export function useReverseGoodsReceipt(organizationId: string, id: string) {
  return useApiMutation({
    call: (body: ReverseGoodsRequest, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/goods-receipts/{id}/reverse", {
          params: {
            path: { id },
            header: { "Idempotency-Key": idempotencyKey },
          },
          body,
        }),
      ),
    // A reversal puts the order back, so its cached list is stale too.
    invalidates: () => [
      receiptsKeys.all(organizationId),
      receiptsKeys.detail(organizationId, id),
      purchasingKeys.all(organizationId),
    ],
    refresh: true,
  });
}

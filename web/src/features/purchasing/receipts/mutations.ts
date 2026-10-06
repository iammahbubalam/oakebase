import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { receiptsKeys } from "./keys";
import type { EveryField } from "@/data/forms/fields";
import type { components } from "@/generated/schema";

type CreateGoodsReceiptRequest = components["schemas"]["CreateGoodsReceiptRequest"];

export function useCreateGoodsReceipt(organizationId: string) {
  return useApiMutation({
    call: (body: EveryField<CreateGoodsReceiptRequest>, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/goods-receipts", {
          params: { query: { organizationId }, header: { "Idempotency-Key": idempotencyKey } },
          body,
        }),
      ),
    invalidates: () => [receiptsKeys.all(organizationId)],
    refresh: true,
  });
}

export function useReverseGoodsReceipt(organizationId: string, id: string) {
  return useApiMutation({
    call: (_: void, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/goods-receipts/{id}/reverse", {
          params: { path: { id }, query: { organizationId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      ),
    invalidates: () => [receiptsKeys.all(organizationId), receiptsKeys.detail(organizationId, id)],
    refresh: true,
  });
}

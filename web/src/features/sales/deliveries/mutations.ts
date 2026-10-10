import { api, unwrap } from "@/data/api/browser";
import type { EveryField } from "@/data/forms/fields";
import { useApiMutation } from "@/data/query/mutation";
import type { components } from "@/generated/schema";
import { salesOrdersKeys } from "../orders/keys";
import { deliveriesKeys } from "./keys";

/** Record a delivery. One Idempotency-Key per open form, so a retried *Save* replays; the order's page is refreshed too (its status and delivered quantities change). */
export function useRecordDelivery(organizationId: string) {
  return useApiMutation({
    call: (body: EveryField<components["schemas"]["RecordDeliveryRequest"]>, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/deliveries", { params: { header: { "Idempotency-Key": idempotencyKey } }, body }),
      ),
    invalidates: () => [deliveriesKeys.all(organizationId), salesOrdersKeys.all(organizationId)],
    refresh: true,
  });
}

/** Reverse a delivery with its own business time; stock returns and the order's delivered quantities fall back. */
export function useReverseDelivery(organizationId: string, id: string) {
  return useApiMutation({
    call: (body: components["schemas"]["ReverseDeliveryRequest"], { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/deliveries/{id}/reverse", {
          params: { path: { id }, header: { "Idempotency-Key": idempotencyKey } },
          body,
        }),
      ),
    invalidates: () => [deliveriesKeys.all(organizationId), salesOrdersKeys.all(organizationId)],
    refresh: true,
  });
}

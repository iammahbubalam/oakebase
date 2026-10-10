import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import type { components } from "@/generated/schema";
import type { SalesOrderCommand } from "./commands";
import { salesOrdersKeys } from "./keys";

/** Create a DRAFT order. One Idempotency-Key per open form, so a retried *Save* replays (rule E1). */
export function useCreateSalesOrder(organizationId: string) {
  return useApiMutation({
    call: (body: components["schemas"]["CreateSalesOrderRequest"], { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/sales-orders", { params: { header: { "Idempotency-Key": idempotencyKey } }, body }),
      ),
    invalidates: () => [salesOrdersKeys.all(organizationId)],
    refresh: true,
  });
}

const COMMAND_PATHS = {
  confirm: "/api/v1/sales-orders/{id}/confirm",
  cancel: "/api/v1/sales-orders/{id}/cancel",
  close: "/api/v1/sales-orders/{id}/close",
} as const satisfies Record<SalesOrderCommand, string>;

/**
 * Confirm, cancel or close one order. Goes through `unwrap`, so a refusal (409 credit limit,
 * `INVENTORY.INSUFFICIENT_STOCK`, wrong status …) is thrown and shown — never reported as success.
 * The intent key is per button press; the page is refreshed so the new status shows.
 */
export function useSalesOrderCommand(organizationId: string, orderId: string) {
  return useApiMutation({
    call: (command: SalesOrderCommand, { idempotencyKey }) =>
      unwrap(
        api.POST(COMMAND_PATHS[command], {
          params: { path: { id: orderId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      ),
    invalidates: () => [salesOrdersKeys.all(organizationId)],
    refresh: true,
  });
}

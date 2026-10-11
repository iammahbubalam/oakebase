import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { customerReceiptsKeys } from "../receipts/keys";
import { deliveriesKeys } from "../deliveries/keys";
import { salesInvoicesKeys } from "../invoices/keys";
import { salesOrdersKeys } from "../orders/keys";
import { toQuickSaleRequest, type QuickSaleFormValues } from "./schemas";

/**
 * Sell in one step: order, delivery, invoice and (when paid now) receipt, in one transaction behind one Idempotency-Key.
 * Four lists change, so all four are invalidated.
 */
export function useQuickSale(
  organizationId: string,
  timeZone: string | null,
  uomOf: (productId: string) => string,
) {
  return useApiMutation({
    call: (values: QuickSaleFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/sales-orders/quick-sale", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: toQuickSaleRequest(values, organizationId, timeZone, uomOf),
        }),
      ),
    invalidates: () => [
      salesOrdersKeys.all(organizationId),
      deliveriesKeys.all(organizationId),
      salesInvoicesKeys.all(organizationId),
      customerReceiptsKeys.all(organizationId),
    ],
    refresh: true,
  });
}

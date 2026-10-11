import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { customerPricesKeys } from "./keys";
import { toSetCustomerPriceRequest, type CustomerPriceFormValues } from "./schemas";

/** Set a customer's price from a moment. One Idempotency-Key per open form; the history is server-rendered, so the page refreshes. */
export function useSetCustomerPrice(
  organizationId: string,
  customerId: string,
  timeZone: string | null,
  uomOf: (productId: string) => string,
) {
  return useApiMutation({
    call: (values: CustomerPriceFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/customer-prices", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: toSetCustomerPriceRequest(values, customerId, organizationId, timeZone, uomOf),
        }),
      ),
    invalidates: () => [customerPricesKeys.forCustomer(organizationId, customerId)],
    refresh: true,
  });
}

import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { invoicesKeys } from "../invoices/keys";
import { paymentsKeys } from "./keys";
import { toRecordSupplierPaymentRequest, type SupplierPaymentFormValues } from "./schemas";

export function useCreateSupplierPayment(organizationId: string, timeZone: string | null) {
  return useApiMutation({
    call: (values: SupplierPaymentFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/supplier-payments", {
          params: {
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: toRecordSupplierPaymentRequest(values, organizationId, timeZone),
        }),
      ),
    invalidates: () => [paymentsKeys.all(organizationId), invoicesKeys.all(organizationId)],
    refresh: true,
  });
}

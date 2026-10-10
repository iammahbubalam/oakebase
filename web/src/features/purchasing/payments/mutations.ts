import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { invoicesKeys } from "../invoices/keys";
import { paymentsKeys } from "./keys";
import type { EveryField } from "@/data/forms/fields";
import type { components } from "@/generated/schema";

export function useCreateSupplierPayment(organizationId: string) {
  return useApiMutation({
    call: (body: EveryField<components["schemas"]["RecordSupplierPaymentRequest"]>, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/supplier-payments", {
          params: {
            header: { "Idempotency-Key": idempotencyKey },
          },
          body,
        }),
      ),
    invalidates: () => [paymentsKeys.all(organizationId), invoicesKeys.all(organizationId)],
    refresh: true,
  });
}

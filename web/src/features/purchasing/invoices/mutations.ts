import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { invoicesKeys } from "./keys";
import type { EveryField } from "@/data/forms/fields";
import type { components } from "@/generated/schema";

export function useCreateSupplierInvoice(organizationId: string) {
  return useApiMutation({
    call: (body: EveryField<components["schemas"]["RecordSupplierInvoiceRequest"]>, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/supplier-invoices", {
          params: {
            header: { "Idempotency-Key": idempotencyKey },
          },
          body,
        }),
      ),
    invalidates: () => [invoicesKeys.all(organizationId)],
    refresh: true,
  });
}

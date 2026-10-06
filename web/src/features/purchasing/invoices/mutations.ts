import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { invoicesKeys } from "./keys";
import { toRecordSupplierInvoiceRequest, type SupplierInvoiceFormValues } from "./schemas";

export function useCreateSupplierInvoice(organizationId: string, timeZone: string | null) {
  return useApiMutation({
    call: (values: SupplierInvoiceFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/supplier-invoices", {
          params: {
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: toRecordSupplierInvoiceRequest(values, organizationId, timeZone),
        }),
      ),
    invalidates: () => [invoicesKeys.all(organizationId)],
    refresh: true,
  });
}

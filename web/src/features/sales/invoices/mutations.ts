import { api, unwrap } from "@/data/api/browser";
import type { EveryField } from "@/data/forms/fields";
import { useApiMutation } from "@/data/query/mutation";
import type { components } from "@/generated/schema";
import { salesInvoicesKeys } from "./keys";

/** Record a sales invoice. One Idempotency-Key per open form, so a retried *Save* replays instead of billing twice. */
export function useRecordSalesInvoice(organizationId: string) {
  return useApiMutation({
    call: (body: EveryField<components["schemas"]["RecordSalesInvoiceRequest"]>, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/sales-invoices", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body,
        }),
      ),
    invalidates: () => [salesInvoicesKeys.all(organizationId)],
    refresh: true,
  });
}

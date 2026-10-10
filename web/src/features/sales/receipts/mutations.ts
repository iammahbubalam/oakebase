import { api, unwrap } from "@/data/api/browser";
import type { EveryField } from "@/data/forms/fields";
import { useApiMutation } from "@/data/query/mutation";
import type { components } from "@/generated/schema";
import { salesInvoicesKeys } from "../invoices/keys";
import { customerReceiptsKeys } from "./keys";

/** Record money received for one invoice. One Idempotency-Key per open form; the invoice's status and balance change, so its keys are invalidated too. */
export function useRecordCustomerReceipt(organizationId: string) {
  return useApiMutation({
    call: (body: EveryField<components["schemas"]["RecordCustomerReceiptRequest"]>, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/customer-receipts", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body,
        }),
      ),
    invalidates: () => [customerReceiptsKeys.all(organizationId), salesInvoicesKeys.all(organizationId)],
    refresh: true,
  });
}

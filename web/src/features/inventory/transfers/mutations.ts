import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { batchesKeys } from "../batches/keys";
import { transfersKeys } from "./keys";
import { toTransferStockRequest, type TransferFormValues } from "./schemas";

export function useCreateTransfer(organizationId: string, timeZone: string | null) {
  return useApiMutation({
    call: (values: TransferFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/inventory/transfers", {
          params: {
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: toTransferStockRequest(values, timeZone),
        }),
      ),
    invalidates: () => [
      transfersKeys.all(organizationId),
      transfersKeys.balances(organizationId),
      transfersKeys.movements(organizationId),
      batchesKeys.all(organizationId),
    ],
    refresh: true,
  });
}

import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { batchesKeys } from "../batches/keys";
import { adjustmentsKeys } from "../adjustments/keys";
import { toOpeningRequests, type OpeningStockValues } from "./schemas";

/**
 * Open a place's stock: one stock-in adjustment per row, in order. One press is one intent; each row's `Idempotency-Key` is derived
 * from it (`<key>-<row>`), so a retried press replays the rows that already went through. Rows already written are skipped
 * (`done`), reported through `onRowDone`; the first failure stops the run and the error says nothing was written after it — the
 * page is redrawn so the books the first rows opened show.
 */
export function useOpenStock(organizationId: string, timeZone: string | null) {
  return useApiMutation({
    call: async (
      input: { values: OpeningStockValues; done: ReadonlySet<number>; onRowDone: (index: number) => void },
      { idempotencyKey },
    ) => {
      const requests = toOpeningRequests(input.values, timeZone);
      let written = 0;
      for (const [index, body] of requests.entries()) {
        if (input.done.has(index)) continue;
        await unwrap(
          api.POST("/api/v1/inventory/adjustments", {
            params: { header: { "Idempotency-Key": `${idempotencyKey}-${index}` } },
            body,
          }),
        );
        input.onRowDone(index);
        written += 1;
      }
      return written;
    },
    invalidates: () => [adjustmentsKeys.all(organizationId), batchesKeys.all(organizationId)],
    refresh: true,
    refreshOnError: true,
  });
}

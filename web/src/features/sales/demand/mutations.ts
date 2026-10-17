import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { salesOrdersKeys } from "../orders/keys";
import { templatesKeys } from "../templates/keys";
import { inBatches } from "./commands";

/**
 * "Prepare all": the draft orders of every standing order due on the day that has none yet, in calls of at most 200 (the
 * backend's limit). One press is one intent: its `Idempotency-Key` gives every call its own derived key (`<key>-0`, `<key>-1`…),
 * so a retried press replays the calls that already went through and carries on with the rest — and two calls never share a key
 * with different contents. If a call fails, the calls before it are real: the page is redrawn (`refreshOnError`) so they show, and
 * a second press prepares only what is left. Resolves with how many draft orders the calls returned.
 */
export function usePrepareAllDrafts(organizationId: string) {
  return useApiMutation({
    call: async (input: { date: string; templateIds: readonly string[] }, { idempotencyKey }) => {
      let prepared = 0;
      for (const [index, batch] of inBatches(input.templateIds).entries()) {
        const result = await unwrap(
          api.POST("/api/v1/recurring-order-templates/due/drafts", {
            params: { header: { "Idempotency-Key": `${idempotencyKey}-${index}` } },
            body: { date: input.date, templateIds: batch },
          }),
        );
        prepared += result.orders.length;
      }
      return prepared;
    },
    invalidates: (_prepared, { date }) => [
      templatesKeys.due(organizationId, date),
      salesOrdersKeys.all(organizationId),
    ],
    refresh: true,
    // The calls before a failing one are real: the page is redrawn either way.
    refreshOnError: true,
  });
}

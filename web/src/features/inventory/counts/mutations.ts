import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { countsKeys } from "./keys";
import {
  toOpenCountRequest,
  toReplaceLinesRequest,
  type CountSheetValues,
  type OpenCountFormValues,
} from "./schemas";

/** Someone else got there first: the count is no longer a draft (posted or cancelled meanwhile). */
const ALREADY_ACTED = ["INVENTORY.COUNT_NOT_DRAFT"] as const;

const afterCount = (organizationId: string) => () => [
  countsKeys.all(organizationId),
  countsKeys.balances(organizationId),
  countsKeys.movements(organizationId),
];

/** Open a count (a draft). One Idempotency-Key per open form: a retried press opens one count. */
export function useOpenCount(organizationId: string, timeZone: string | null) {
  return useApiMutation({
    call: (values: OpenCountFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/stock-counts", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: toOpenCountRequest(values, timeZone),
        }),
      ),
    invalidates: afterCount(organizationId),
    refresh: true,
  });
}

/** Save the whole sheet (`PUT`), with `If-Match` for the version that was shown. */
export function useSaveSheet(organizationId: string, count: { id: string; version: number }) {
  return useApiMutation({
    call: (values: CountSheetValues) =>
      unwrap(
        api.PUT("/api/v1/stock-counts/{id}/lines", {
          params: { path: { id: count.id }, header: { "If-Match": ifMatch(count.version) } },
          body: toReplaceLinesRequest(values),
        }),
      ),
    invalidates: () => [countsKeys.detail(organizationId, count.id)],
    refresh: true,
    alreadyDone: ALREADY_ACTED,
  });
}

/** Post (the books change: adjustments and one journal entry) or cancel (nothing changes). */
export function useEndCount(organizationId: string, id: string) {
  return useApiMutation({
    call: (how: "post" | "cancel", { idempotencyKey }) =>
      unwrap(
        how === "post"
          ? api.POST("/api/v1/stock-counts/{id}/post", {
              params: { path: { id }, header: { "Idempotency-Key": idempotencyKey } },
            })
          : api.POST("/api/v1/stock-counts/{id}/cancel", {
              params: { path: { id }, header: { "Idempotency-Key": idempotencyKey } },
            }),
      ),
    invalidates: afterCount(organizationId),
    refresh: true,
    alreadyDone: ALREADY_ACTED,
  });
}

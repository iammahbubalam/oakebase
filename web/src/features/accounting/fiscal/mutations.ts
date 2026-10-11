import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { fiscalKeys } from "./keys";
import type { FiscalYearFormValues } from "./schemas";

/** Open a fiscal year: the backend creates its monthly periods. */
export function useCreateFiscalYear(organizationId: string) {
  return useApiMutation({
    call: (values: FiscalYearFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/fiscal-years", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: { organizationId, startsOn: values.startsOn },
        }),
      ),
    invalidates: () => [fiscalKeys.all(organizationId)],
    refresh: true,
  });
}

/** Close or reopen one period. Closing stops postings dated in it; reopening allows them again. */
export function useSetPeriodStatus(organizationId: string, periodId: string) {
  return useApiMutation({
    call: (to: "close" | "reopen") =>
      unwrap(
        to === "close"
          ? api.POST("/api/v1/fiscal-periods/{id}/close", { params: { path: { id: periodId } } })
          : api.POST("/api/v1/fiscal-periods/{id}/reopen", { params: { path: { id: periodId } } }),
      ),
    invalidates: () => [fiscalKeys.all(organizationId)],
    refresh: true,
  });
}

import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { journalKeys } from "./keys";
import { toCreateJournalRequest, type JournalFormValues, type ReverseFormValues } from "./schemas";
import { fromLocalInput } from "@/domain/datetime";

/** Post a manual entry. The Idempotency-Key is required: one per open form. */
export function usePostJournalEntry(organizationId: string, timeZone: string | null) {
  return useApiMutation({
    call: (values: JournalFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/journal-entries", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: toCreateJournalRequest(values, organizationId, timeZone),
        }),
      ),
    invalidates: () => [journalKeys.all(organizationId)],
    refresh: true,
  });
}

/** Reverse an entry with a mirror dated `occurredAt`. */
export function useReverseJournalEntry(organizationId: string, entryId: string, timeZone: string | null) {
  return useApiMutation({
    call: (values: ReverseFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/journal-entries/{id}/reverse", {
          params: { path: { id: entryId }, header: { "Idempotency-Key": idempotencyKey } },
          body: { occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC") },
        }),
      ),
    invalidates: () => [journalKeys.all(organizationId)],
    refresh: true,
  });
}

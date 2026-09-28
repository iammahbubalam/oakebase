import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { normalizeCode } from "@/domain/code";
import { unitsKeys } from "./keys";
import type { UnitFormValues } from "./schemas";

/**
 * Create a unit. The backend takes the organization the user is working in (its permission scope)
 * even though the unit itself is shared by every organization.
 */
export function useCreateUnit(organizationId: string) {
  return useApiMutation({
    call: (values: UnitFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/uoms", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: { organizationId, code: normalizeCode(values.code), name: values.name.trim() },
        }),
      ),
    invalidates: () => [unitsKeys.all()],
  });
}

/** Rename — the code never changes; `If-Match` guards against a concurrent rename. */
export function useUpdateUnit(organizationId: string, unit: { id: string; version: number }) {
  return useApiMutation({
    call: (values: UnitFormValues) =>
      unwrap(
        api.PUT("/api/v1/uoms/{id}", {
          params: { path: { id: unit.id }, header: { "If-Match": ifMatch(unit.version) } },
          body: { organizationId, name: values.name.trim() },
        }),
      ),
    invalidates: () => [unitsKeys.all()],
  });
}

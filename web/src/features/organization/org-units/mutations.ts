import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { orgUnitsKeys } from "./keys";
import { toCreateOrgUnitRequest, toUpdateOrgUnitRequest, type OrgUnitFormValues } from "./schemas";

/** Every structure write redraws the page: units decide who reaches which places, so the session's tree changes with them. */
export function useCreateOrgUnit(organizationId: string) {
  return useApiMutation({
    call: (values: OrgUnitFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/org-units", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: toCreateOrgUnitRequest(values, organizationId),
        }),
      ),
    invalidates: () => [orgUnitsKeys.all(organizationId)],
    refresh: true,
  });
}

export function useUpdateOrgUnit(organizationId: string, unit: { id: string; version: number }) {
  return useApiMutation({
    call: (values: OrgUnitFormValues) =>
      unwrap(
        api.PUT("/api/v1/org-units/{id}", {
          params: { path: { id: unit.id }, header: { "If-Match": ifMatch(unit.version) } },
          body: toUpdateOrgUnitRequest(values),
        }),
      ),
    invalidates: () => [orgUnitsKeys.all(organizationId)],
    refresh: true,
  });
}

export function useSetOrgUnitStatus(organizationId: string, orgUnitId: string) {
  return useApiMutation({
    call: (to: "archive" | "activate") =>
      unwrap(
        to === "archive"
          ? api.POST("/api/v1/org-units/{id}/archive", { params: { path: { id: orgUnitId } } })
          : api.POST("/api/v1/org-units/{id}/activate", { params: { path: { id: orgUnitId } } }),
      ),
    invalidates: () => [orgUnitsKeys.all(organizationId)],
    refresh: true,
  });
}

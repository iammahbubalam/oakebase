import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { locationTypesKeys } from "./keys";
import {
  toCreateLocationTypeRequest,
  toUpdateLocationTypeRequest,
  type LocationTypeFormValues,
} from "./schemas";

/** A type only feeds the "New location" form, but the page is server-rendered, so every write redraws it. */
export function useCreateLocationType(organizationId: string) {
  return useApiMutation({
    call: (values: LocationTypeFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/location-types", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: toCreateLocationTypeRequest(values, organizationId),
        }),
      ),
    invalidates: () => [locationTypesKeys.all(organizationId)],
    refresh: true,
  });
}

export function useUpdateLocationType(organizationId: string, type: { id: string; version: number }) {
  return useApiMutation({
    call: (values: LocationTypeFormValues) =>
      unwrap(
        api.PUT("/api/v1/location-types/{id}", {
          params: { path: { id: type.id }, header: { "If-Match": ifMatch(type.version) } },
          body: toUpdateLocationTypeRequest(values),
        }),
      ),
    invalidates: () => [locationTypesKeys.all(organizationId)],
    refresh: true,
  });
}

export function useSetLocationTypeStatus(organizationId: string, typeId: string) {
  return useApiMutation({
    call: (to: "archive" | "activate") =>
      unwrap(
        to === "archive"
          ? api.POST("/api/v1/location-types/{id}/archive", { params: { path: { id: typeId } } })
          : api.POST("/api/v1/location-types/{id}/activate", { params: { path: { id: typeId } } }),
      ),
    invalidates: () => [locationTypesKeys.all(organizationId)],
    refresh: true,
  });
}

import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { locationsKeys } from "./keys";
import { toCreateLocationRequest, toUpdateLocationRequest, type LocationFormValues } from "./schemas";

/**
 * Every structure write redraws the page: the places, the org units and what the signed-in person may reach are all
 * server-rendered from the same two lists, so a move or a new place changes what the menu and the pickers offer.
 */
export function useCreateLocation(organizationId: string) {
  return useApiMutation({
    call: (values: LocationFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/locations", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: toCreateLocationRequest(values, organizationId),
        }),
      ),
    invalidates: () => [locationsKeys.all(organizationId)],
    refresh: true,
  });
}

/** Save the whole place (a `PUT`), with `If-Match` for the version that was shown. */
export function useUpdateLocation(organizationId: string, place: { id: string; version: number }) {
  return useApiMutation({
    call: (values: LocationFormValues) =>
      unwrap(
        api.PUT("/api/v1/locations/{id}", {
          params: { path: { id: place.id }, header: { "If-Match": ifMatch(place.version) } },
          body: toUpdateLocationRequest(values),
        }),
      ),
    invalidates: () => [locationsKeys.all(organizationId)],
    refresh: true,
  });
}

export function useSetLocationStatus(organizationId: string, locationId: string) {
  return useApiMutation({
    call: (to: "archive" | "activate") =>
      unwrap(
        to === "archive"
          ? api.POST("/api/v1/locations/{id}/archive", { params: { path: { id: locationId } } })
          : api.POST("/api/v1/locations/{id}/activate", { params: { path: { id: locationId } } }),
      ),
    invalidates: () => [locationsKeys.all(organizationId)],
    refresh: true,
  });
}

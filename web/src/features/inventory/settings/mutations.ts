import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { stockRulesKeys } from "./keys";
import { toUpdateStockRulesRequest, type StockRulesFormValues } from "./schemas";

/** Save a place's stock rules with `If-Match` for the version read (`"0"` when they were never saved). */
export function useUpdateStockRules(organizationId: string, place: { id: string; version: number }) {
  return useApiMutation({
    call: (values: StockRulesFormValues) =>
      unwrap(
        api.PUT("/api/v1/inventory/locations/{locationId}/settings", {
          params: { path: { locationId: place.id }, header: { "If-Match": ifMatch(place.version) } },
          body: toUpdateStockRulesRequest(values),
        }),
      ),
    invalidates: () => [stockRulesKeys.place(organizationId, place.id)],
  });
}

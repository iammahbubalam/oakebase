import { useQuery } from "@tanstack/react-query";
import { api, unwrap } from "@/data/api/browser";
import { stockRulesKeys } from "./keys";
import { toStockRules } from "./mappers";

/** One place's stock rules, read when its dialog opens (so the version sent back is the one just read). Never cached: a stale version would only be refused. */
export function useStockRules(organizationId: string, locationId: string) {
  return useQuery({
    queryKey: stockRulesKeys.place(organizationId, locationId),
    queryFn: async () =>
      toStockRules(
        await unwrap(
          api.GET("/api/v1/inventory/locations/{locationId}/settings", { params: { path: { locationId } } }),
        ),
      ),
    gcTime: 0,
    staleTime: 0,
  });
}

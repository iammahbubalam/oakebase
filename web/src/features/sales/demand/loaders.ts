import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import type { DemandFilters } from "./schemas";

/** The day's demand, narrowed by place or org unit when asked. Read-only; the server limits it to what this person may read. */
export async function loadDemand(organizationId: string, date: string, filters: DemandFilters) {
  return unwrap(
    serverApi.GET("/api/v1/sales/demand", {
      params: {
        query: { organizationId, date, locationId: filters.locationId, orgUnitId: filters.orgUnitId },
      },
    }),
  );
}

import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { toWarehouseRow } from "./mappers";

/** Every warehouse the user may see in the organization (filtered by scope; bounded, not paged). */
export async function loadWarehouses(organizationId: string) {
  const warehouses = await unwrap(
    serverApi.GET("/api/v1/organizations/{organizationId}/warehouses", {
      params: { path: { organizationId } },
    }),
  );
  return warehouses.map(toWarehouseRow).sort((a, b) => a.code.localeCompare(b.code));
}

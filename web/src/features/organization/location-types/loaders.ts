import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { sortLocationTypes, toLocationTypeRow, type LocationTypeRow } from "./mappers";

/** Every type this company can use — its own and the built-in ones — archived included (the screen shows them). */
export async function loadLocationTypes(organizationId: string): Promise<LocationTypeRow[]> {
  const views = await unwrap(
    serverApi.GET("/api/v1/organizations/{organizationId}/location-types", {
      params: { path: { organizationId } },
    }),
  );
  return sortLocationTypes(views.map(toLocationTypeRow));
}

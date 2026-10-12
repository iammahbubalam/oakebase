import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { sortOrganizations, toOrganizationRow, type OrganizationRow } from "./mappers";

/** Every company, archived ones included (a super administrator manages them all). */
export async function loadOrganizations(): Promise<OrganizationRow[]> {
  const views = await unwrap(serverApi.GET("/api/v1/organizations"));
  return sortOrganizations(views.map(toOrganizationRow));
}

import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { toCompanyDetails } from "./mappers";

/** The organization's own record (the user may hold ORGANIZATION.READ; otherwise this is a 404). */
export async function loadCompany(organizationId: string) {
  return toCompanyDetails(
    await unwrap(serverApi.GET("/api/v1/organizations/{id}", { params: { path: { id: organizationId } } })),
  );
}

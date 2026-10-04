import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { toBranchRow } from "./mappers";

/** Every branch the user may see in the organization (the backend filters by scope; bounded, not paged). */
export async function loadBranches(organizationId: string) {
  const branches = await unwrap(
    serverApi.GET("/api/v1/organizations/{organizationId}/branches", {
      params: { path: { organizationId } },
    }),
  );
  return branches.map(toBranchRow).sort((a, b) => a.code.localeCompare(b.code));
}

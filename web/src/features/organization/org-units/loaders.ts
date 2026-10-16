import "server-only";
import { loadStructureViews } from "@/data/session/structure";
import { toOrgUnitOptions, type OrgUnitOption } from "./mappers";

/** Every org unit the caller may read, in tree order. Shares the request's cached read with the permission check. */
export async function loadOrgUnitOptions(organizationId: string): Promise<OrgUnitOption[]> {
  const { orgUnits } = await loadStructureViews(organizationId);
  return toOrgUnitOptions(orgUnits);
}

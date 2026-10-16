import "server-only";
import { loadStructureViews } from "@/data/session/structure";
import type { Session } from "@/domain/access";
import { toOrgUnitOptions, type OrgUnitOption } from "./mappers";
import { buildOrgUnitsScreen, type OrgUnitsScreen } from "./screen";

/** Every org unit the caller may read, in tree order. Shares the request's cached read with the permission check. */
export async function loadOrgUnitOptions(organizationId: string): Promise<OrgUnitOption[]> {
  const { orgUnits } = await loadStructureViews(organizationId);
  return toOrgUnitOptions(orgUnits);
}

/** The Org units screen, from the list the permission check already read (one fetch per request). */
export async function loadOrgUnitsScreen(session: Session, organizationId: string): Promise<OrgUnitsScreen> {
  const { orgUnits } = await loadStructureViews(organizationId);
  return buildOrgUnitsScreen(session, organizationId, orgUnits);
}

/** Org unit names by id, for showing the unit stamped on a document or movement. Unreadable (no `ORG_UNIT_READ`) → empty: no name, never an id. */
export async function loadOrgUnitNames(organizationId: string): Promise<Record<string, string>> {
  try {
    const { orgUnits } = await loadStructureViews(organizationId);
    return Object.fromEntries(orgUnits.map((u) => [u.id, u.name]));
  } catch {
    return {};
  }
}

import "server-only";
import { cache } from "react";
import { isApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import type { Session, Structure } from "@/domain/access";
import type { components } from "@/generated/schema";

export type LocationView = components["schemas"]["LocationView"];
export type OrgUnitView = components["schemas"]["OrgUnitView"];

/**
 * The organization's locations and org units, **as far as this caller may read them** (both lists are filtered to
 * what their grants reach and need `LOCATION_READ` / `ORG_UNIT_READ` — guide §3.7). Read once per request (`React.cache`),
 * so the permission check and the Locations screens share one fetch. Never kept across requests (D8): a revoked grant or a
 * moved location is visible on the next navigation.
 */
export const loadStructureViews = cache(
  async (organizationId: string): Promise<{ locations: LocationView[]; orgUnits: OrgUnitView[] }> => {
    const [locations, orgUnits] = await Promise.all([
      unreadableAsEmpty(
        unwrap(
          serverApi.GET("/api/v1/organizations/{organizationId}/locations", {
            params: { path: { organizationId } },
          }),
        ),
      ),
      unreadableAsEmpty(
        unwrap(
          serverApi.GET("/api/v1/organizations/{organizationId}/org-units", {
            params: { path: { organizationId } },
          }),
        ),
      ),
    ]);
    return { locations, orgUnits };
  },
);

/**
 * Reading places needs `LOCATION_READ`, reading org units `ORG_UNIT_READ`: a person may hold one and not the other (a shop manager
 * reads their places, not the regions above). A list that is refused (403) is simply empty for them — the other still loads —
 * and a check that needs the missing half answers `unknown` (the chain is incomplete), never a wrong `no`.
 */
async function unreadableAsEmpty<T>(read: Promise<T[]>): Promise<T[]> {
  try {
    return await read;
  } catch (error) {
    if (isApiError(error) && error.category === "forbidden") return [];
    throw error;
  }
}

/** The edges `can()` walks, from the two lists. Pure. */
export function buildStructure(
  organizationId: string,
  views: { locations: readonly LocationView[]; orgUnits: readonly OrgUnitView[] },
): Structure {
  return {
    organizationId,
    locations: new Map(
      views.locations.map((l) => [
        l.id,
        { parentLocationId: l.parentLocationId, effectiveOrgUnitId: l.effectiveOrgUnitId },
      ]),
    ),
    orgUnits: new Map(views.orgUnits.map((u) => [u.id, { parentOrgUnitId: u.parentOrgUnitId }])),
  };
}

/**
 * Whether answering a permission check for this person can need the tree. A super admin and an organization-wide holder
 * never do (an organization grant covers everything; an exact grant needs no walk), so they pay for no extra request.
 */
export function needsStructure(session: Session): boolean {
  return !session.superAdmin && session.grants.some((g) => g.scopeType !== "ORGANIZATION");
}

/** The session with the structure attached when it is needed; if the lists cannot be read the check degrades to `unknown`. */
export async function withStructure(session: Session, organizationId: string): Promise<Session> {
  if (!needsStructure(session)) return session;
  try {
    return {
      ...session,
      structure: buildStructure(organizationId, await loadStructureViews(organizationId)),
    };
  } catch {
    // Not readable (a person whose only grants are organization-wide and unrelated to structure, B-008): leave it out; `access()` answers `unknown` and the server decides.
    return session;
  }
}

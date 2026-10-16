import type { LocationChoice } from "@/components/patterns/location-options";
import { can, locationTarget, type Session } from "@/domain/access";
import { locationChain } from "@/domain/access-chain";
import { Permission } from "@/generated/permissions";
import type { LocationView, OrgUnitView } from "@/data/session/structure";
import { buildStructure } from "@/data/session/structure";
import { toLocationOptions, toOrgUnitOptions } from "@/features/organization/server";

export type AssignScopes = {
  /** May the whole organization be chosen as the scope. */
  organization: boolean;
  orgUnits: LocationChoice[];
  locations: LocationChoice[];
};

const places = (n: number) => `covers ${n} ${n === 1 ? "place" : "places"}`;

/**
 * Where this person may grant a role: only scopes where they hold `ROLE_ASSIGN` (guide R1 — someone who may staff one location may
 * staff only that location), from the real trees, each with how many places it covers *today* — information, never a promise: a
 * grant covers whatever lies beneath the scope later too. The server still checks every grant (R1–R4) and may refuse.
 */
export function buildAssignScopes(
  session: Session,
  organizationId: string,
  data: { locations: readonly LocationView[]; orgUnits: readonly OrgUnitView[] },
): AssignScopes {
  const structure = buildStructure(organizationId, data);
  const live = data.locations.filter((l) => l.status === "ACTIVE" && l.usage !== "TRANSIT");
  const covered = (match: (chain: ReturnType<typeof locationChain>) => boolean) =>
    live.filter((l) => match(locationChain(structure, l.id, null))).length;
  const mayAssign = (target: Parameters<typeof can>[2]) =>
    can(session, Permission.IDENTITY_ROLE_ASSIGN, target);

  const locations = toLocationOptions(data.locations)
    .filter((o) => o.status === "ACTIVE" && !o.system && mayAssign(locationTarget(organizationId, o.id)))
    .map((o) => ({
      id: o.id,
      label: `${o.label} — ${places(covered((chain) => chain.nodes.has(`LOCATION:${o.id}`)))}`,
      depth: o.depth,
    }));
  const orgUnits = toOrgUnitOptions(data.orgUnits)
    .filter((u) => u.status === "ACTIVE" && mayAssign({ type: "ORG_UNIT", id: u.id, organizationId }))
    .map((u) => ({
      id: u.id,
      depth: u.depth,
      label: `${u.label} — ${places(covered((chain) => chain.nodes.has(`ORG_UNIT:${u.id}`)))}`,
    }));
  return {
    organization: mayAssign({ type: "ORGANIZATION", id: organizationId }),
    orgUnits,
    locations,
  };
}

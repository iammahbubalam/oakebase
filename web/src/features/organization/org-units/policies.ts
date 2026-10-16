import { access, can, canAnywhere, type Session, type Target } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canReadOrgUnits(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.ORGANIZATION_ORG_UNIT_READ, organizationId);
}

export function canCreateOrgUnitAnywhere(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.ORGANIZATION_ORG_UNIT_MANAGE, organizationId);
}

/** A unit is managed at its parent unit; a top-level one at the organization (guide §4: "the unit's parent, else the organization"). */
function managingTarget(organizationId: string, parentOrgUnitId: string | null): Target {
  return parentOrgUnitId
    ? { type: "ORG_UNIT", id: parentOrgUnitId, organizationId }
    : { type: "ORGANIZATION", id: organizationId };
}

/** Rename, move or archive this unit. `unknown` is offered; the server decides. */
export function canManageOrgUnit(
  session: Session,
  organizationId: string,
  unit: { parentOrgUnitId: string | null },
): boolean {
  return (
    access(
      session,
      Permission.ORGANIZATION_ORG_UNIT_MANAGE,
      managingTarget(organizationId, unit.parentOrgUnitId),
    ) !== "no"
  );
}

/** A unit can be created under, or moved under, this one: the manage permission at it. */
export function canPlaceUnderOrgUnit(session: Session, organizationId: string, orgUnitId: string): boolean {
  return can(session, Permission.ORGANIZATION_ORG_UNIT_MANAGE, managingTarget(organizationId, orgUnitId));
}

/** A unit can be created, or moved, to the top level: the manage permission at the organization. */
export function canPlaceOrgUnitAtTop(session: Session, organizationId: string): boolean {
  return can(session, Permission.ORGANIZATION_ORG_UNIT_MANAGE, managingTarget(organizationId, null));
}

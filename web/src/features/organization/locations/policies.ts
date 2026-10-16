import { access, can, canAnywhere, locationTarget, type Session, type Target } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** Any location screen: `LOCATION_READ` somewhere (the list shows what the caller reaches). */
export function canReadLocations(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.ORGANIZATION_LOCATION_READ, organizationId);
}

/** May create a place somewhere: shows the New button; the form then offers only where it may be created. */
export function canCreateLocationAnywhere(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.ORGANIZATION_LOCATION_MANAGE, organizationId);
}

/**
 * What *contains* a place, for the authority over its structure (guide §3.10): the place it sits in, else the org unit that
 * operates it, else the organization. Moving, retyping, switching abilities and archiving need the manage permission *there*
 * — a place's own manager can change only its name and contact.
 */
export function containerTarget(
  organizationId: string,
  place: { parentLocationId: string | null; orgUnitId: string | null },
): Target {
  if (place.parentLocationId) return locationTarget(organizationId, place.parentLocationId);
  if (place.orgUnitId) return { type: "ORG_UNIT", id: place.orgUnitId, organizationId };
  return { type: "ORGANIZATION", id: organizationId };
}

/** Structural changes: `LOCATION_MANAGE` at the container. `unknown` is offered; the server decides. */
export function canManageStructure(
  session: Session,
  organizationId: string,
  place: { parentLocationId: string | null; orgUnitId: string | null },
): boolean {
  return (
    access(session, Permission.ORGANIZATION_LOCATION_MANAGE, containerTarget(organizationId, place)) !== "no"
  );
}

/** Name, address, phone and email: `LOCATION_MANAGE` at the place itself (or above it). */
export function canEditBasics(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.ORGANIZATION_LOCATION_MANAGE, locationTarget(organizationId, locationId));
}

/** A new place can be put *inside* this one, or this one can be the destination of a move: `LOCATION_MANAGE` at it. */
export function canPlaceInside(session: Session, organizationId: string, locationId: string): boolean {
  return canEditBasics(session, organizationId, locationId);
}

/** A place can be created under, or moved under, this org unit. */
export function canPlaceUnderUnit(session: Session, organizationId: string, orgUnitId: string): boolean {
  return can(session, Permission.ORGANIZATION_LOCATION_MANAGE, {
    type: "ORG_UNIT",
    id: orgUnitId,
    organizationId,
  });
}

/** A place can be created at the top, under no place and no unit: `LOCATION_MANAGE` at the organization. */
export function canPlaceAtTop(session: Session, organizationId: string): boolean {
  return can(session, Permission.ORGANIZATION_LOCATION_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

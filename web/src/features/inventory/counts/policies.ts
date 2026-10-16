import { can, canAnywhere, locationTarget, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** May see counts somewhere: reading needs `INVENTORY.READ` at the place; opening and filling one needs `COUNT`. */
export function canUseCountsAnywhere(session: Session, organizationId: string): boolean {
  return (
    canAnywhere(session, Permission.INVENTORY_READ, organizationId) ||
    canAnywhere(session, Permission.INVENTORY_COUNT, organizationId)
  );
}

/** May open a count somewhere: shows the New count entry. */
export function canCountAnywhere(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.INVENTORY_COUNT, organizationId);
}

/** Open, fill in and cancel a count of this place: `INVENTORY.COUNT` there. */
export function canCountAt(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.INVENTORY_COUNT, locationTarget(organizationId, locationId));
}

/** Post a count of this place: `COUNT` **and** `ADJUST` there (without `ADJUST` the sheet is blind and cannot be posted). */
export function canPostCountAt(session: Session, organizationId: string, locationId: string): boolean {
  return (
    canCountAt(session, organizationId, locationId) &&
    can(session, Permission.INVENTORY_ADJUST, locationTarget(organizationId, locationId))
  );
}

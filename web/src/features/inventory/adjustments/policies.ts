import { can, canAnywhere, locationTarget, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canAdjustAnywhere(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.INVENTORY_ADJUST, organizationId);
}

/** `INVENTORY.ADJUST` at the place (or a container above it). */
export function canAdjustAt(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.INVENTORY_ADJUST, locationTarget(organizationId, locationId));
}

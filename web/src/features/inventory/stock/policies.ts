import { can, canAnywhere, locationTarget, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** May see stock somewhere (organization-wide, or at some place or org unit). */
export function canReadInventory(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.INVENTORY_READ, organizationId);
}

/** The places offered are those the user may read: `INVENTORY.READ` at the place or any container above it. */
export function canReadInventoryAt(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.INVENTORY_READ, locationTarget(organizationId, locationId));
}

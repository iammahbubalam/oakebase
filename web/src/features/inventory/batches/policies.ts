import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canReadInventory(session: Session, organizationId: string): boolean {
  return can(session, Permission.INVENTORY_READ, { type: "ORGANIZATION", id: organizationId });
}

export function canAdjustInventory(session: Session, organizationId: string): boolean {
  return can(session, Permission.INVENTORY_ADJUST, { type: "ORGANIZATION", id: organizationId });
}

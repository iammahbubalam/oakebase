import { can, canAnywhere, warehouseScope, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canAdjustAnywhere(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.INVENTORY_ADJUST, organizationId);
}

export function canAdjustAt(session: Session, organizationId: string, warehouseId: string): boolean {
  return can(session, Permission.INVENTORY_ADJUST, warehouseScope(organizationId, warehouseId));
}

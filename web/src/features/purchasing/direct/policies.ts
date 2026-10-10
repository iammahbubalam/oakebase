import { can, canAnywhere, warehouseScope, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canDirectPurchase(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.PURCHASING_DIRECT_PURCHASE, organizationId);
}

/** The warehouses offered on the form are those the user may buy into. */
export function canDirectPurchaseAt(session: Session, organizationId: string, warehouseId: string): boolean {
  return can(session, Permission.PURCHASING_DIRECT_PURCHASE, warehouseScope(organizationId, warehouseId));
}

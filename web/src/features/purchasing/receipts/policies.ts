import { can, canAnywhere, warehouseScope, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** May receive goods somewhere (organization or any warehouse): shows the entry points. */
export function canReceivePurchasing(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.PURCHASING_RECEIVE, organizationId);
}

/** May receive into, or reverse a receipt of, **this** warehouse (`GoodsReceiptService` checks the receipt's warehouse). */
export function canReceiveAt(session: Session, organizationId: string, warehouseId: string): boolean {
  return can(session, Permission.PURCHASING_RECEIVE, warehouseScope(organizationId, warehouseId));
}

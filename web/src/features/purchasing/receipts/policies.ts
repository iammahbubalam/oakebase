import { can, canAnywhere, locationTarget, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** May receive goods somewhere (organization or any place): shows the entry points. */
export function canReceivePurchasing(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.PURCHASING_RECEIVE, organizationId);
}

/** May receive into, or reverse a receipt of, **this** place (`GoodsReceiptService` checks the receipt's place). */
export function canReceiveAt(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.PURCHASING_RECEIVE, locationTarget(organizationId, locationId));
}

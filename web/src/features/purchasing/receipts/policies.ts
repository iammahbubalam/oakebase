import { can, canAnywhere, locationTarget, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** What to do when no place can receive goods: the fix is in Locations, not in anyone's permissions (guide §3.3). */
export const RECEIVING_FIX =
  "Switch receiving on for a place under Organization → Locations — a manager of that place, or of what contains it, can.";

/** May receive goods somewhere (organization or any place): shows the entry points. */
export function canReceivePurchasing(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.PURCHASING_RECEIVE, organizationId);
}

/** May receive into, or reverse a receipt of, **this** place (`GoodsReceiptService` checks the receipt's place). */
export function canReceiveAt(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.PURCHASING_RECEIVE, locationTarget(organizationId, locationId));
}

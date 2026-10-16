import { can, canAnywhere, locationTarget, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canDirectPurchase(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.PURCHASING_DIRECT_PURCHASE, organizationId);
}

/** The places offered on the form are those the user may buy into. */
export function canDirectPurchaseAt(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.PURCHASING_DIRECT_PURCHASE, locationTarget(organizationId, locationId));
}

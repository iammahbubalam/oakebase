import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canDirectPurchase(session: Session, organizationId: string): boolean {
  return can(session, Permission.PURCHASING_DIRECT_PURCHASE, { type: "ORGANIZATION", id: organizationId });
}

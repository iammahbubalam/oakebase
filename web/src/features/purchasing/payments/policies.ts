import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canPayPurchasing(session: Session, organizationId: string): boolean {
  return can(session, Permission.PURCHASING_PAY, { type: "ORGANIZATION", id: organizationId });
}

import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canReceivePurchasing(session: Session, organizationId: string): boolean {
  return can(session, Permission.PURCHASING_RECEIVE, { type: "ORGANIZATION", id: organizationId });
}

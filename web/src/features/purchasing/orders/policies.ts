import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canManagePurchasing(session: Session, organizationId: string): boolean {
  return can(session, Permission.PURCHASING_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

export function canApprovePurchasing(session: Session, organizationId: string): boolean {
  return can(session, Permission.PURCHASING_APPROVE, { type: "ORGANIZATION", id: organizationId });
}

export function canReadPurchasing(session: Session, organizationId: string): boolean {
  return can(session, Permission.PURCHASING_READ, { type: "ORGANIZATION", id: organizationId });
}

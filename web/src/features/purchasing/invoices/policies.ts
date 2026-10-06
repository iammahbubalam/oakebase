import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canInvoicePurchasing(session: Session, organizationId: string): boolean {
  return can(session, Permission.PURCHASING_INVOICE, { type: "ORGANIZATION", id: organizationId });
}

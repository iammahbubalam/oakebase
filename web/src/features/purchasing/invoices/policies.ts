import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canInvoicePurchasing(session: Session, organizationId: string): boolean {
  return can(session, Permission.PURCHASING_INVOICE, { type: "ORGANIZATION", id: organizationId });
}

/**
 * May read the money documents — supplier invoices, payments and the supplier statement. The backend
 * requires `PURCHASING.READ` at the **organization** for these (a grant at one place is not enough).
 */
export function canReadPurchasingFinance(session: Session, organizationId: string): boolean {
  return can(session, Permission.PURCHASING_READ, { type: "ORGANIZATION", id: organizationId });
}

import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** Setting a customer's price needs `SALES.MANAGE_PRICES` at the organization. */
export function canManagePrices(session: Session, organizationId: string): boolean {
  return can(session, Permission.SALES_MANAGE_PRICES, { type: "ORGANIZATION", id: organizationId });
}

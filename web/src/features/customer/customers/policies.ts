import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** Create, edit, move through the pipeline and archive customers: `CUSTOMER.MANAGE` at the organization. */
export function canManageCustomers(session: Session, organizationId: string): boolean {
  return can(session, Permission.CUSTOMER_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

/** Look customers up (pickers and filters): `CUSTOMER.READ` at the organization. */
export function canReadCustomers(session: Session, organizationId: string): boolean {
  return can(session, Permission.CUSTOMER_READ, { type: "ORGANIZATION", id: organizationId });
}

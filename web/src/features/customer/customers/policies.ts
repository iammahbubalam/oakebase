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

/**
 * Set or clear a customer address's place on the map: `CUSTOMER.LOCATE` — or `CUSTOMER.MANAGE`, which also allows it (core plan 31).
 * LOCATE exists so a delivery man or field rep can correct a pin without being able to edit, archive or re-stage customers.
 */
export function canLocateCustomers(session: Session, organizationId: string): boolean {
  const organization = { type: "ORGANIZATION", id: organizationId } as const;
  return (
    can(session, Permission.CUSTOMER_LOCATE, organization) ||
    can(session, Permission.CUSTOMER_MANAGE, organization)
  );
}

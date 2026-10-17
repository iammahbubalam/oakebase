import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canManageSuppliers(session: Session, organizationId: string): boolean {
  return can(session, Permission.SUPPLIER_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

/** Look suppliers up (pickers and filters): `SUPPLIER.READ` at the organization. */
export function canReadSuppliers(session: Session, organizationId: string): boolean {
  return can(session, Permission.SUPPLIER_READ, { type: "ORGANIZATION", id: organizationId });
}

import { can, canAnywhere, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/**
 * Reading types needs no permission of its own beyond reading places (the type is part of a place); managing them is the
 * company-level `LOCATION_TYPE_MANAGE`. The built-in types are shared and never editable by anyone.
 */
export function canReadLocationTypes(session: Session, organizationId: string): boolean {
  return (
    canAnywhere(session, Permission.ORGANIZATION_LOCATION_READ, organizationId) ||
    canManageLocationTypes(session, organizationId)
  );
}

export function canManageLocationTypes(session: Session, organizationId: string): boolean {
  return can(session, Permission.ORGANIZATION_LOCATION_TYPE_MANAGE, {
    type: "ORGANIZATION",
    id: organizationId,
  });
}

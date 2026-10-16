import { can, canAnywhere, locationTarget, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** May manage standing orders at some place: shows the form to create one. */
export function canManageTemplatesAnywhere(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.SALES_MANAGE_TEMPLATES, organizationId);
}

/** Creating, changing, pausing and archiving a standing order needs `SALES.MANAGE_TEMPLATES` at the place it delivers from. */
export function canManageTemplatesAt(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.SALES_MANAGE_TEMPLATES, locationTarget(organizationId, locationId));
}

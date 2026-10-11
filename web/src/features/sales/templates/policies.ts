import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** Creating, changing, pausing and archiving a standing order needs `SALES.MANAGE_TEMPLATES` at the organization. */
export function canManageTemplates(session: Session, organizationId: string): boolean {
  return can(session, Permission.SALES_MANAGE_TEMPLATES, { type: "ORGANIZATION", id: organizationId });
}

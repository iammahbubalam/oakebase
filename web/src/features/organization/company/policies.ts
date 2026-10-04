import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** Edit the company details: `ORGANIZATION.MANAGE` at the organization. */
export function canManageCompany(session: Session, organizationId: string): boolean {
  return can(session, Permission.ORGANIZATION_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

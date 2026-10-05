import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canReadRoles(session: Session, organizationId: string): boolean {
  return can(session, Permission.IDENTITY_ROLE_READ, { type: "ORGANIZATION", id: organizationId });
}

export function canManageRoles(session: Session, organizationId: string): boolean {
  return can(session, Permission.IDENTITY_ROLE_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

export function canAssignRoles(session: Session, organizationId: string): boolean {
  return can(session, Permission.IDENTITY_ROLE_ASSIGN, { type: "ORGANIZATION", id: organizationId });
}

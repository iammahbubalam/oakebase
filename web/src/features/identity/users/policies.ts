import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canReadUsers(session: Session, organizationId: string): boolean {
  return can(session, Permission.IDENTITY_USER_READ, { type: "ORGANIZATION", id: organizationId });
}

export function canManageUsers(session: Session, organizationId: string): boolean {
  return can(session, Permission.IDENTITY_USER_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

export function canRevokeUserSessions(session: Session, organizationId: string): boolean {
  return can(session, Permission.IDENTITY_SESSION_REVOKE, { type: "ORGANIZATION", id: organizationId });
}

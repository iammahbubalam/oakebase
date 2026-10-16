import { can, canAnywhere, type Session } from "@/domain/access";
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

/** May assign roles somewhere: shows the Assign button. `ROLE_ASSIGN` is checked at the scope being granted (guide R1), so this is "anywhere". */
export function canAssignRolesAnywhere(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.IDENTITY_ROLE_ASSIGN, organizationId);
}

/**
 * The permissions this person may put in a role: everything for a super admin; otherwise only what they hold somewhere (guide R2),
 * and never an `IDENTITY.*` permission (R4 — not delegable). The picker offers these; the server still decides.
 * `null` means "all" (a super admin).
 */
export function grantablePermissions(session: Session, organizationId: string): ReadonlySet<string> | null {
  if (session.superAdmin) return null;
  return new Set(
    Object.values(Permission).filter(
      (code) => !code.startsWith("IDENTITY.") && canAnywhere(session, code, organizationId),
    ),
  );
}

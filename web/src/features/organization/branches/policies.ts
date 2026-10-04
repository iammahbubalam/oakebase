import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** New branch: `ORGANIZATION.BRANCH_MANAGE` at the organization. */
export function canCreateBranch(session: Session, organizationId: string): boolean {
  return can(session, Permission.ORGANIZATION_BRANCH_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

/** Edit / archive one branch: the same permission at that branch (or the organization). */
export function canManageBranch(session: Session, organizationId: string, branchId: string): boolean {
  return can(session, Permission.ORGANIZATION_BRANCH_MANAGE, {
    type: "BRANCH",
    id: branchId,
    organizationId,
  });
}

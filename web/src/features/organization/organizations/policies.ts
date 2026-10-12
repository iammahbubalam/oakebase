import type { Session } from "@/domain/access";

/** Creating, archiving and listing every company is a super administrator's act (the backend refuses anyone else). */
export function canManageOrganizations(session: Session): boolean {
  return session.superAdmin;
}

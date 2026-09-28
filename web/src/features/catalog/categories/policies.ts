import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** Create, rename and archive categories: `CATALOG.CATEGORY_MANAGE` at the organization. */
export function canManageCategories(session: Session, organizationId: string): boolean {
  return can(session, Permission.CATALOG_CATEGORY_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

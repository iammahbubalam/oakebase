import type { Session } from "@/domain/access";
import { canAnywhere } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/**
 * Create and rename units: `CATALOG.UOM_MANAGE`. Units are global, so the backend checks it without
 * a record scope; held at the organization is how it is granted in practice.
 */
export function canManageUnits(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.CATALOG_UOM_MANAGE, organizationId);
}

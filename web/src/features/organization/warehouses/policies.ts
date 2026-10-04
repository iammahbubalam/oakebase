import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** New warehouse: `ORGANIZATION.WAREHOUSE_MANAGE` at the organization. */
export function canCreateWarehouse(session: Session, organizationId: string): boolean {
  return can(session, Permission.ORGANIZATION_WAREHOUSE_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

/** Edit / archive one warehouse: the same permission at that warehouse (or the organization). */
export function canManageWarehouse(session: Session, organizationId: string, warehouseId: string): boolean {
  return can(session, Permission.ORGANIZATION_WAREHOUSE_MANAGE, {
    type: "WAREHOUSE",
    id: warehouseId,
    organizationId,
  });
}

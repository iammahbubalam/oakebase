import { can, canAnywhere, warehouseScope, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** May see stock somewhere (organization or any warehouse). */
export function canReadInventory(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.INVENTORY_READ, organizationId);
}

/** The warehouses offered are those the user may read (`InventoryService.requireWarehouseReadable`). */
export function canReadInventoryAt(session: Session, organizationId: string, warehouseId: string): boolean {
  return can(session, Permission.INVENTORY_READ, warehouseScope(organizationId, warehouseId));
}

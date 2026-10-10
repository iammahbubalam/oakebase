import { can, canAnywhere, warehouseScope, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canTransferAnywhere(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.INVENTORY_TRANSFER, organizationId);
}

/** Both warehouses of a transfer must be ones the user may transfer at (`requireWarehouseTransferable`). */
export function canTransferAt(session: Session, organizationId: string, warehouseId: string): boolean {
  return can(session, Permission.INVENTORY_TRANSFER, warehouseScope(organizationId, warehouseId));
}

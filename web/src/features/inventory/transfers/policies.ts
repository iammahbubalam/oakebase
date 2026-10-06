import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canTransferInventory(
  session: Session,
  organizationId: string,
  fromWarehouseId: string,
  toWarehouseId: string,
): boolean {
  return (
    can(session, Permission.INVENTORY_TRANSFER, { type: "WAREHOUSE", id: fromWarehouseId, organizationId }) &&
    can(session, Permission.INVENTORY_TRANSFER, { type: "WAREHOUSE", id: toWarehouseId, organizationId })
  );
}

import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

export function canReadSales(session: Session, organizationId: string): boolean {
  return can(session, Permission.SALES_READ, { type: "ORGANIZATION", id: organizationId });
}

export function canSellSales(session: Session, organizationId: string, warehouseId: string): boolean {
  return can(session, Permission.SALES_SELL, { type: "WAREHOUSE", id: warehouseId, organizationId });
}

export function canManageSales(session: Session, organizationId: string): boolean {
  return can(session, Permission.SALES_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

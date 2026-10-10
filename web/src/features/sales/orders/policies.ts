import { can, canAnywhere, warehouseScope, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/**
 * May see sales orders: `SALES.READ` at the organization or at any warehouse — warehouse staff read
 * their own warehouse's orders and the backend returns only those (core `SalesOrderService`).
 */
export function canReadSales(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.SALES_READ, organizationId);
}

/** Confirming (and creating) an order needs `SALES.SELL` at the order's warehouse. */
export function canSellSales(session: Session, organizationId: string, warehouseId: string): boolean {
  return can(session, Permission.SALES_SELL, warehouseScope(organizationId, warehouseId));
}

/** May sell from at least one warehouse: shows the entry point to creating orders. */
export function canSellAnywhere(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.SALES_SELL, organizationId);
}

/** Cancelling and closing need `SALES.MANAGE` at the organization. */
export function canManageSales(session: Session, organizationId: string): boolean {
  return can(session, Permission.SALES_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

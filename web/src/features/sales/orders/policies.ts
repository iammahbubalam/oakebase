import { can, canAnywhere, locationTarget, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/*
 * Sales is checked at the **place** (rule 18, two keys): a person sells, takes cash and reads at the places they hold the
 * permission at — a grant covers everything beneath it — and the place must also be set up to sell (the `SELL` capability,
 * which the forms show as "not set up", never as a missing permission). The server's lists already return only what the
 * caller reaches; these answer "may I see this button" for one document's place.
 */

/** What to do when no place can sell: the fix is in Locations, not in anyone's permissions (guide §3.3). */
export const SELLING_FIX =
  "Switch selling on for a place under Organization → Locations — a manager of that place, or of what contains it, can.";

/** May see sales somewhere (organization-wide or at some place): the menu entry, the hub and the lists. */
export function canReadSales(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.SALES_READ, organizationId);
}

/** Selling (creating, confirming, delivering, invoicing, quick sale) needs `SALES.SELL` at the document's place. */
export function canSellSales(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.SALES_SELL, locationTarget(organizationId, locationId));
}

/** May sell at at least one place: shows the entry point to creating orders. */
export function canSellAnywhere(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.SALES_SELL, organizationId);
}

/** Cancelling and closing need `SALES.MANAGE` at the order's place. */
export function canManageSales(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.SALES_MANAGE, locationTarget(organizationId, locationId));
}

/** The money documents — sales invoices and customer receipts — are read at the document's place like the rest. */
export function canReadSalesFinance(session: Session, organizationId: string): boolean {
  return canReadSales(session, organizationId);
}

/** Invoicing a delivery needs `SALES.SELL` at the delivery's place (and reading it there). */
export function canInvoiceSales(session: Session, organizationId: string, locationId: string): boolean {
  return (
    can(session, Permission.SALES_READ, locationTarget(organizationId, locationId)) &&
    canSellSales(session, organizationId, locationId)
  );
}

/** May invoice at at least one place: shows the entry points. */
export function canInvoiceAnywhere(session: Session, organizationId: string): boolean {
  return canReadSales(session, organizationId) && canSellAnywhere(session, organizationId);
}

/** Recording what a customer paid needs `SALES.RECEIVE` at the receipt's place — a cashier collects at their own place. */
export function canReceiveMoney(session: Session, organizationId: string, locationId: string): boolean {
  return can(session, Permission.SALES_RECEIVE, locationTarget(organizationId, locationId));
}

/** May collect money at at least one place: shows the entry points. */
export function canReceiveMoneyAnywhere(session: Session, organizationId: string): boolean {
  return canAnywhere(session, Permission.SALES_RECEIVE, organizationId);
}

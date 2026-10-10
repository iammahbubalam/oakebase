import "server-only";

export { loadBatchesScreen } from "./batches/loaders";
export { canAdjustInventory, canReadInventory } from "./batches/policies";
export { loadAdjustmentReferences } from "./adjustments/loaders";
export { loadMovementsScreen } from "./movements/loaders";
export { canReadInventory as canReadMovements } from "./movements/policies";
export { loadStockBalancesScreen } from "./stock/loaders";
export { canReadInventory as canReadStock } from "./stock/policies";

import type { Session } from "@/domain/access";
import type { InventoryLink } from "./components/inventory-page";
import { canAdjustInventory, canReadInventory } from "./batches/policies";

export function inventoryLinks(session: Session, organizationId: string): InventoryLink[] {
  const links: InventoryLink[] = [];
  if (canReadInventory(session, organizationId)) {
    links.push({
      path: "/inventory/stock",
      title: "Stock on hand",
      description: "Balances, reservations, and valuation per warehouse.",
    });
    links.push({
      path: "/inventory/movements",
      title: "Movement ledger",
      description: "Immutable log of receipts, issues, transfers, and adjustments.",
    });
  }
  if (canAdjustInventory(session, organizationId)) {
    links.push({
      path: "/inventory/adjustments/new",
      title: "Stock adjustment",
      description: "Record adjustments for recount, damage, wastage or opening balance.",
    });
    links.push({
      path: "/inventory/transfers/new",
      title: "Stock transfer",
      description: "Move inventory between warehouses in a single command.",
    });
  }
  return links;
}
export { MOVEMENT_FILTERS } from "./movements/schemas";
export { STOCK_FILTERS, toStockFilters } from "./stock/schemas";

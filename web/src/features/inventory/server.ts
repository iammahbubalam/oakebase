import "server-only";

export { loadBatchesScreen } from "./batches/loaders";
export { canManageBatches, canReadBatches } from "./batches/policies";
export { canAdjustAnywhere, canAdjustAt } from "./adjustments/policies";
export { canTransferAnywhere, canTransferAt } from "./transfers/policies";
export { canReadInventory, canReadInventoryAt } from "./stock/policies";
export { loadAdjustmentReferences } from "./adjustments/loaders";
export { loadMovementsScreen } from "./movements/loaders";
export { loadReservationsScreen } from "./reservations/loaders";
export { RESERVATION_FILTERS } from "./reservations/schemas";
export { loadStockBalancesScreen } from "./stock/loaders";

import type { Session } from "@/domain/access";
import type { InventoryLink } from "./components/inventory-page";
import { canAdjustAnywhere } from "./adjustments/policies";
import { canReadInventory } from "./stock/policies";
import { canTransferAnywhere } from "./transfers/policies";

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
    links.push({
      path: "/inventory/reservations",
      title: "Reservations",
      description: "Stock set aside for confirmed sales orders, and what is still held.",
    });
  }
  if (canAdjustAnywhere(session, organizationId)) {
    links.push({
      path: "/inventory/adjustments/new",
      title: "Stock adjustment",
      description: "Record adjustments for recount, damage, wastage or opening balance.",
    });
  }
  if (canTransferAnywhere(session, organizationId)) {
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

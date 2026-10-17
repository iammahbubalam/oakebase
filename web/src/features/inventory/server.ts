import "server-only";

export { loadBatchesScreen } from "./batches/loaders";
export { canManageBatches, canReadBatches } from "./batches/policies";
export { canAdjustAnywhere, canAdjustAt } from "./adjustments/policies";
export {
  canOpenTransferAnywhere,
  canReceiveAt,
  canRequestInto,
  canSendFrom,
  canUseTransfersAnywhere,
} from "./transfers/policies";
export { loadTransfer, loadTransfersScreen } from "./transfers/loaders";
export { TRANSFER_FILTERS } from "./transfers/schemas";
export { transferActions } from "./transfers/mappers";
export { canReadInventory, canReadInventoryAt } from "./stock/policies";
export { loadReadableStockLocations, loadStockLocations } from "./locations/loaders";
export type { StockLocation } from "./locations/mappers";
export { loadAdjustmentReferences } from "./adjustments/loaders";
export { loadMovementsScreen } from "./movements/loaders";
export { loadReservationsScreen } from "./reservations/loaders";
export { RESERVATION_FILTERS } from "./reservations/schemas";
export { loadBatchLabels, loadCount, loadCountsScreen } from "./counts/loaders";
export { countActions } from "./counts/mappers";
export { COUNT_FILTERS } from "./counts/schemas";
export { canCountAnywhere, canCountAt, canPostCountAt, canUseCountsAnywhere } from "./counts/policies";
export { loadStockRulesScreen } from "./settings/loaders";
export { canManageStockRulesAnywhere } from "./settings/policies";
export { loadStockBalancesScreen } from "./stock/loaders";

import type { Session } from "@/domain/access";
import type { InventoryLink } from "./components/inventory-page";
import { canAdjustAnywhere } from "./adjustments/policies";
import { canUseCountsAnywhere } from "./counts/policies";
import { canManageStockRulesAnywhere } from "./settings/policies";
import { canReadInventory } from "./stock/policies";
import { canUseTransfersAnywhere } from "./transfers/policies";

export function inventoryLinks(session: Session, organizationId: string): InventoryLink[] {
  const links: InventoryLink[] = [];
  if (canReadInventory(session, organizationId)) {
    links.push({
      path: "/inventory/stock",
      title: "Stock on hand",
      description: "What each location holds: balances, reservations and value.",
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
  if (canAdjustAnywhere(session, organizationId)) {
    links.push({
      path: "/inventory/opening-stock",
      title: "Opening stock",
      description: "Enter what each place holds the day you start; the books open with the same value.",
    });
  }
  if (canUseTransfersAnywhere(session, organizationId)) {
    links.push({
      path: "/inventory/transfers",
      title: "Transfers",
      description: "Ask for stock, send it, and confirm it arrived — between any locations.",
    });
  }
  if (canUseCountsAnywhere(session, organizationId)) {
    links.push({
      path: "/inventory/counts",
      title: "Stock counts",
      description: "Count a place's shelves and correct the books to what is really there.",
    });
  }
  if (canManageStockRulesAnywhere(session, organizationId)) {
    links.push({
      path: "/inventory/settings",
      title: "Stock rules",
      description: "How stock behaves at each place — for example whether it may go below zero.",
    });
  }
  return links;
}
export { MOVEMENT_FILTERS } from "./movements/schemas";
export { STOCK_FILTERS, toStockFilters } from "./stock/schemas";

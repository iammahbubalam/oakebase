import { subtractDecimals, QUANTITY_SCALE } from "@/domain/decimal";
import type { components } from "@/generated/schema";

export type StockBalanceListView = components["schemas"]["StockBalanceListView"];

export type StockBalanceRow = {
  locationId: string;
  productId: string;
  productCode: string;
  productName: string;
  batchId: string | null;
  batchNo: string | null;
  /** The unit every quantity on this row is counted in (the product's base unit). */
  baseUomCode: string;
  quantityOnHand: string;
  quantityReserved: string;
  availableQty: string;
  unitCost: string;
  totalValue: string | null;
};

export function toStockBalanceRow(view: StockBalanceListView): StockBalanceRow {
  return {
    locationId: view.locationId,
    productId: view.productId,
    productCode: view.productCode,
    productName: view.productName,
    batchId: view.batchId,
    batchNo: null,
    baseUomCode: view.baseUomCode,
    quantityOnHand: view.quantityOnHand,
    quantityReserved: view.quantityReserved,
    availableQty: subtractDecimals(view.quantityOnHand, view.quantityReserved, QUANTITY_SCALE),
    unitCost: view.avgUnitCost,
    totalValue: view.totalValue,
  };
}

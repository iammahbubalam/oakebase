import { subtractDecimals, QUANTITY_SCALE } from "@/domain/decimal";
import type { components } from "@/generated/schema";

export type StockBalanceListView = components["schemas"]["StockBalanceListView"];

export type StockBalanceRow = {
  warehouseId: string;
  productId: string;
  productCode: string;
  productName: string;
  batchId: string | null;
  batchNo: string | null;
  quantityOnHand: string;
  quantityReserved: string;
  availableQty: string;
  unitCost: string;
  totalValue: string | null;
};

export function toStockBalanceRow(view: StockBalanceListView): StockBalanceRow {
  return {
    warehouseId: view.warehouseId,
    productId: view.productId,
    productCode: view.productCode,
    productName: view.productName,
    batchId: view.batchId,
    batchNo: null,
    quantityOnHand: view.quantityOnHand,
    quantityReserved: view.quantityReserved,
    availableQty: subtractDecimals(view.quantityOnHand, view.quantityReserved, QUANTITY_SCALE),
    unitCost: view.avgUnitCost,
    totalValue: view.totalValue,
  };
}

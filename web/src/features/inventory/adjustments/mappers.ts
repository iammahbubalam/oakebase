import type { components } from "@/generated/schema";

export type StockMovementView = components["schemas"]["StockMovementView"];
export type AdjustmentReasonCode = components["schemas"]["AdjustStockRequest"]["reasonCode"];

export const REASON_LABELS: Record<AdjustmentReasonCode, string> = {
  OPENING_BALANCE: "Opening balance",
  CUSTOMER_RETURN: "Customer return",
  RECOUNT: "Recount",
  WASTAGE: "Wastage",
  DAMAGE: "Damage",
  PROCESS_LOSS: "Process loss",
  EXPIRY: "Expiry",
  THEFT: "Theft",
  TRANSIT_LOSS: "Lost in transit",
  OTHER: "Other",
};

export const INCREASE_REASONS: AdjustmentReasonCode[] = [
  "OPENING_BALANCE",
  "CUSTOMER_RETURN",
  "RECOUNT",
  "OTHER",
];

export const DECREASE_REASONS: AdjustmentReasonCode[] = [
  "WASTAGE",
  "DAMAGE",
  "PROCESS_LOSS",
  "EXPIRY",
  "THEFT",
  "RECOUNT",
  "OTHER",
];

export type StockMovementRow = {
  id: string;
  locationId: string;
  productId: string;
  batchId: string | null;
  quantity: string;
  unitCost: string;
  totalCost: string | null;
  movementType: string;
  reasonCode: AdjustmentReasonCode | null;
  reasonDetail: string | null;
  occurredAt: string;
  createdAt: string;
};

export function toStockMovementRow(view: StockMovementView): StockMovementRow {
  return {
    id: view.id,
    locationId: view.locationId,
    productId: view.productId,
    batchId: view.batchId,
    quantity: view.quantity,
    unitCost: view.unitCost,
    totalCost: view.totalCost,
    movementType: view.movementType,
    reasonCode: view.reasonCode as AdjustmentReasonCode | null,
    reasonDetail: view.reasonDetail,
    occurredAt: view.occurredAt,
    createdAt: view.createdAt,
  };
}

export type ProductAdjustmentOption = {
  id: string;
  code: string;
  name: string;
  unit: string;
  batchTracked: boolean;
};

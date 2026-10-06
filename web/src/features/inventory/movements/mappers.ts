import type { components } from "@/generated/schema";

export type StockMovementListView = components["schemas"]["StockMovementListView"];
export type MovementType = StockMovementListView["movementType"];
export type AdjustmentReasonCode = NonNullable<StockMovementListView["reasonCode"]>;

export type MovementRow = {
  id: string;
  warehouseId: string;
  productId: string;
  productCode: string;
  productName: string;
  batchId: string | null;
  quantity: string;
  movementType: MovementType;
  reasonCode: AdjustmentReasonCode | null;
  reasonDetail: string | null;
  sourceDocType: string;
  sourceDocId: string;
  occurredAt: string;
};

export function toMovementRow(view: StockMovementListView): MovementRow {
  return {
    id: view.id,
    warehouseId: view.warehouseId,
    productId: view.productId,
    productCode: view.productCode,
    productName: view.productName,
    batchId: view.batchId,
    quantity: view.quantity,
    movementType: view.movementType,
    reasonCode: view.reasonCode as AdjustmentReasonCode | null,
    reasonDetail: view.reasonDetail,
    sourceDocType: view.sourceDocType,
    sourceDocId: view.sourceDocId,
    occurredAt: view.occurredAt,
  };
}

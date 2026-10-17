import type { components } from "@/generated/schema";

export type StockMovementListView = components["schemas"]["StockMovementListView"];
export type MovementType = StockMovementListView["movementType"];
export type AdjustmentReasonCode = NonNullable<StockMovementListView["reasonCode"]>;

export type MovementRow = {
  id: string;
  locationId: string;
  productId: string;
  productCode: string;
  productName: string;
  batchId: string | null;
  quantity: string;
  /** The unit the quantity is counted in (the product's base unit). */
  baseUomCode: string;
  movementType: MovementType;
  reasonCode: AdjustmentReasonCode | null;
  reasonDetail: string | null;
  sourceDocType: string;
  sourceDocId: string;
  /** The org unit responsible for the place when this was recorded (stamped, never recomputed — rule 19). */
  orgUnitId: string | null;
  occurredAt: string;
};

/** The org unit a movement was stamped with, by name; "—" when none was stamped or the person may not read the unit. */
export function orgUnitLabel(
  row: Pick<MovementRow, "orgUnitId">,
  names: Readonly<Record<string, string>>,
): string {
  return (row.orgUnitId && names[row.orgUnitId]) || "—";
}

export function toMovementRow(view: StockMovementListView): MovementRow {
  return {
    id: view.id,
    locationId: view.locationId,
    productId: view.productId,
    productCode: view.productCode,
    productName: view.productName,
    batchId: view.batchId,
    quantity: view.quantity,
    baseUomCode: view.baseUomCode,
    movementType: view.movementType,
    reasonCode: view.reasonCode as AdjustmentReasonCode | null,
    reasonDetail: view.reasonDetail,
    sourceDocType: view.sourceDocType,
    sourceDocId: view.sourceDocId,
    orgUnitId: view.orgUnitId ?? null,
    occurredAt: view.occurredAt,
  };
}

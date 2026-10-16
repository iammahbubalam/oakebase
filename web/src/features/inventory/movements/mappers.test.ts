import { describe, expect, it } from "vitest";
import { toMovementRow, type StockMovementListView } from "./mappers";

const sampleMovementView: StockMovementListView = {
  id: "mov-1",
  locationId: "wh-1",
  orgUnitId: null,
  productId: "p-1",
  productCode: "MILK-500",
  productName: "Whole Milk 500ml",
  batchId: "b-1",
  quantity: "50.000000",
  movementType: "ADJUSTMENT_IN",
  reasonCode: "OPENING_BALANCE",
  reasonDetail: "Initial audit recount",
  sourceDocType: "STOCK_ADJUSTMENT",
  sourceDocId: "adj-1",
  occurredAt: "2026-10-07T08:00:00Z",
  unitCost: "45.0000",
  totalCost: "2250.0000",
  createdAt: "2026-10-07T08:00:00Z",
  createdBy: "user-1",
};

describe("movements mappers", () => {
  it("maps StockMovementListView to MovementRow", () => {
    const row = toMovementRow(sampleMovementView);
    expect(row).toEqual({
      id: "mov-1",
      locationId: "wh-1",
      productId: "p-1",
      productCode: "MILK-500",
      productName: "Whole Milk 500ml",
      batchId: "b-1",
      quantity: "50.000000",
      movementType: "ADJUSTMENT_IN",
      reasonCode: "OPENING_BALANCE",
      reasonDetail: "Initial audit recount",
      sourceDocType: "STOCK_ADJUSTMENT",
      sourceDocId: "adj-1",
      occurredAt: "2026-10-07T08:00:00Z",
    });
  });
});

import { describe, expect, it } from "vitest";
import {
  DECREASE_REASONS,
  INCREASE_REASONS,
  REASON_LABELS,
  toStockMovementRow,
  type StockMovementView,
} from "./mappers";

const sampleMovement: StockMovementView = {
  id: "mov-1",
  locationId: "wh-1",
  orgUnitId: null,
  productId: "prod-1",
  batchId: "batch-1",
  quantity: "15.000000",
  unitCost: "120.0000",
  totalCost: "1800.0000",
  movementType: "ADJUSTMENT_IN",
  reasonCode: "OPENING_BALANCE",
  reasonDetail: "Initial stock load",
  sourceDocType: "ADJUSTMENT",
  sourceDocId: "adj-1",
  occurredAt: "2026-10-05T10:00:00Z",
  createdAt: "2026-10-05T10:00:00Z",
  createdBy: "admin-1",
};

describe("adjustments mappers", () => {
  it("maps StockMovementView to StockMovementRow", () => {
    const row = toStockMovementRow(sampleMovement);
    expect(row.id).toBe("mov-1");
    expect(row.quantity).toBe("15.000000");
    expect(row.unitCost).toBe("120.0000");
    expect(row.reasonCode).toBe("OPENING_BALANCE");
  });

  it("has labels for all reasons", () => {
    expect(REASON_LABELS.OPENING_BALANCE).toBe("Opening balance");
    expect(REASON_LABELS.WASTAGE).toBe("Wastage");
    expect(REASON_LABELS.DAMAGE).toBe("Damage");
    expect(REASON_LABELS.RECOUNT).toBe("Recount");
  });

  it("partitions reasons into increase and decrease", () => {
    expect(INCREASE_REASONS).toContain("OPENING_BALANCE");
    expect(INCREASE_REASONS).toContain("CUSTOMER_RETURN");
    expect(DECREASE_REASONS).toContain("WASTAGE");
    expect(DECREASE_REASONS).toContain("DAMAGE");
    expect(DECREASE_REASONS).toContain("THEFT");
  });
});

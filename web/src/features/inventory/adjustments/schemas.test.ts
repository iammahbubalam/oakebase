import { describe, expect, it } from "vitest";
import { adjustmentFormDefaults, adjustmentFormSchema, toAdjustStockRequest } from "./schemas";

describe("adjustmentFormSchema", () => {
  it("accepts valid increase adjustment", () => {
    expect(
      adjustmentFormSchema.safeParse({
        warehouseId: "wh-1",
        productId: "p-1",
        batchId: "",
        direction: "INCREASE",
        quantity: "10.5",
        unitCost: "150.00",
        reasonCode: "OPENING_BALANCE",
        reasonDetail: "Stock take",
        occurredAt: "2026-10-05T12:00",
      }).success,
    ).toBe(true);
  });

  it("accepts valid decrease adjustment", () => {
    expect(
      adjustmentFormSchema.safeParse({
        warehouseId: "wh-1",
        productId: "p-1",
        batchId: "b-1",
        direction: "DECREASE",
        quantity: "5",
        unitCost: "",
        reasonCode: "WASTAGE",
        reasonDetail: "Broken jar",
        occurredAt: "2026-10-05T12:00",
      }).success,
    ).toBe(true);
  });

  it("rejects invalid reason for direction", () => {
    // OPENING_BALANCE is not allowed for DECREASE
    expect(
      adjustmentFormSchema.safeParse({
        warehouseId: "wh-1",
        productId: "p-1",
        batchId: "",
        direction: "DECREASE",
        quantity: "5",
        unitCost: "",
        reasonCode: "OPENING_BALANCE",
        reasonDetail: "",
        occurredAt: "2026-10-05T12:00",
      }).success,
    ).toBe(false);

    // WASTAGE is not allowed for INCREASE
    expect(
      adjustmentFormSchema.safeParse({
        warehouseId: "wh-1",
        productId: "p-1",
        batchId: "",
        direction: "INCREASE",
        quantity: "5",
        unitCost: "",
        reasonCode: "WASTAGE",
        reasonDetail: "",
        occurredAt: "2026-10-05T12:00",
      }).success,
    ).toBe(false);
  });

  it("builds AdjustStockRequest with signed quantity", () => {
    const decReq = toAdjustStockRequest(
      {
        warehouseId: "wh-1",
        productId: "p-1",
        batchId: "b-1",
        direction: "DECREASE",
        quantity: "5.5",
        unitCost: "",
        reasonCode: "DAMAGE",
        reasonDetail: "Cracked",
        occurredAt: "2026-10-05T14:00",
      },
      "UTC",
    );
    expect(decReq.quantity).toBe("-5.500000");
    expect(decReq.unitCost).toBe("0.0000");
    expect(decReq.reasonCode).toBe("DAMAGE");
    expect(decReq.batchId).toBe("b-1");

    const incReq = toAdjustStockRequest(
      {
        warehouseId: "wh-1",
        productId: "p-1",
        batchId: "",
        direction: "INCREASE",
        quantity: "12",
        unitCost: "85.50",
        reasonCode: "OPENING_BALANCE",
        reasonDetail: "",
        occurredAt: "2026-10-05T14:00",
      },
      "UTC",
    );
    expect(incReq.quantity).toBe("12.000000");
    expect(incReq.unitCost).toBe("85.5000");
    expect(incReq.occurredAt).toBe("2026-10-05T14:00:00.000Z");
  });

  it("when it happened is required (rule 9): a cleared date is refused, not sent as nothing", () => {
    const result = adjustmentFormSchema.safeParse({
      ...adjustmentFormDefaults("UTC", "wh-1", "p-1"),
      quantity: "1",
      occurredAt: "",
    });
    expect(result.success).toBe(false);
  });

  it("provides defaults", () => {
    const defaults = adjustmentFormDefaults("Asia/Dhaka", "wh-1", "p-1");
    expect(defaults.warehouseId).toBe("wh-1");
    expect(defaults.productId).toBe("p-1");
    expect(defaults.direction).toBe("INCREASE");
    expect(defaults.reasonCode).toBe("OPENING_BALANCE");
  });
});

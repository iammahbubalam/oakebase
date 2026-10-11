import { describe, expect, it } from "vitest";
import { toTransferStockRequest, transferFormDefaults, transferFormSchema } from "./schemas";

const valid = () => ({
  ...transferFormDefaults("Asia/Dhaka", "wh-a", "wh-b", "p-1"),
  quantity: "5",
});

const issues = (values: object) => {
  const result = transferFormSchema.safeParse(values);
  return result.success ? [] : result.error.issues.map((i) => `${String(i.path[0])}: ${i.message}`);
};

describe("stock transfer form", () => {
  it("a valid transfer passes; nothing is pre-selected for the product", () => {
    expect(issues(valid())).toEqual([]);
    expect(transferFormDefaults("UTC", "wh-a", "wh-b").productId).toBe("");
  });

  it("needs a product, two different warehouses and a positive quantity", () => {
    expect(issues({ ...valid(), productId: "" })).toContain("productId: Select a product.");
    expect(issues({ ...valid(), toWarehouseId: "wh-a" })).toContain(
      "toWarehouseId: Source and destination warehouses must be different.",
    );
    for (const quantity of ["", "0", "-1", "abc", "1.1234567"]) {
      expect(issues({ ...valid(), quantity }).join()).toContain("quantity");
    }
  });

  it("when it happened is required (rule 9)", () => {
    expect(issues({ ...valid(), occurredAt: "" }).join()).toContain("occurredAt");
  });

  it("the request has the quantity at full scale, the instant in UTC, and no batch unless one is chosen", () => {
    const request = toTransferStockRequest(
      { ...valid(), occurredAt: "2026-10-10T13:36", quantity: "2.5" },
      "Asia/Dhaka",
    );
    expect(request).toEqual({
      fromWarehouseId: "wh-a",
      toWarehouseId: "wh-b",
      productId: "p-1",
      batchId: undefined,
      quantity: "2.500000",
      occurredAt: "2026-10-10T07:36:00.000Z",
    });
    expect(toTransferStockRequest({ ...valid(), batchId: "b-1" }, "UTC").batchId).toBe("b-1");
  });
});

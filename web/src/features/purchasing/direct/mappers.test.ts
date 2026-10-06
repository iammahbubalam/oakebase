import { describe, expect, it } from "vitest";
import { toDirectPurchaseDetail, toDirectPurchaseRow, type DirectPurchase } from "./mappers";

const sampleDirectPurchase: DirectPurchase = {
  id: "dp-1",
  organizationId: "org-1",
  branchId: "br-1",
  branchCode: "BR-MAIN",
  warehouseId: "wh-1",
  warehouseCode: "WH-MAIN",
  supplierId: "sup-1",
  supplierCode: "SUP-001",
  supplierName: "Farmer Cart",
  referenceNo: "DP-2026-0001",
  occurredAt: "2026-10-06T10:00:00Z",
  memo: "Fresh morning milk",
  createdAt: "2026-10-06T10:00:00Z",
  paymentStatus: "UNPAID",
  amountOutstanding: "250.0000",
  lines: [
    {
      id: "line-1",
      lineNo: 1,
      productId: "prod-1",
      productCode: "P-100",
      productName: "Fresh Milk",
      uomId: "uom-1",
      uomCode: "L",
      batchId: null,
      quantity: "50.0000",
      unitCost: "5.0000",
    },
  ],
};

describe("direct purchases mappers", () => {
  it("maps DirectPurchase to DirectPurchaseRow", () => {
    const row = toDirectPurchaseRow(sampleDirectPurchase);
    expect(row.id).toBe("dp-1");
    expect(row.referenceNo).toBe("DP-2026-0001");
    expect(row.supplierName).toBe("Farmer Cart");
    expect(row.warehouseCode).toBe("WH-MAIN");
    expect(row.totalAmount).toBe("250.0000");
    expect(row.amountOutstanding).toBe("250.0000");
    expect(row.paymentStatus).toBe("UNPAID");
  });

  it("maps DirectPurchase to DirectPurchaseDetail", () => {
    const detail = toDirectPurchaseDetail(sampleDirectPurchase);
    expect(detail).toEqual(sampleDirectPurchase);
  });
});

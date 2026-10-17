import { describe, expect, it } from "vitest";
import { reversalLinkOf, toGoodsReceiptRow, type GoodsReceipt } from "./mappers";

const sampleReceipt: GoodsReceipt = {
  id: "grn-1",
  organizationId: "org-1",
  createdBy: null,
  location: { id: "wh-1", code: "WH-MAIN", name: "Main store" },
  orgUnitId: null,
  supplierId: "sup-1",
  supplierCode: "SUP-001",
  supplierName: "Acme Supplies",
  purchaseOrderId: "po-1",
  grnNo: "GRN-2026-0001",
  reversalOfId: null,
  occurredAt: "2026-10-06T10:00:00Z",
  memo: "Stock received in good order",
  createdAt: "2026-10-06T10:00:00Z",
  invoiceStatus: "NOT_INVOICED",
  lines: [
    {
      id: "line-1",
      purchaseOrderLineId: "po-line-1",
      lineNo: 1,
      productId: "prod-1",
      productCode: "P-100",
      productName: "Sugar",
      uomId: "uom-1",
      uomCode: "KG",
      baseUomId: "u-base",
      baseUomCode: "KG",
      batchId: "batch-1",
      quantity: "50.0000",
      billedQuantity: "0.0000",
      unitCost: "40.0000",
    },
  ],
};

describe("goods receipts mappers", () => {
  it("maps GoodsReceipt to GoodsReceiptRow", () => {
    const row = toGoodsReceiptRow(sampleReceipt);
    expect(row.id).toBe("grn-1");
    expect(row.grnNo).toBe("GRN-2026-0001");
    expect(row.supplierName).toBe("Acme Supplies");
    expect(row.locationCode).toBe("WH-MAIN");
    expect(row.isReversal).toBe(false);
    expect(row.itemCount).toBe(1);
  });

  it("identifies reversals", () => {
    const reversal: GoodsReceipt = {
      ...sampleReceipt,
      reversalOfId: "grn-1",
    };
    const row = toGoodsReceiptRow(reversal);
    expect(row.isReversal).toBe(true);
  });
});

describe("reversalLinkOf", () => {
  const original = { id: "a", grnNo: "GRN-1", reversalOfId: null };
  const mirror = { id: "b", grnNo: "GRN-2", reversalOfId: "a" };
  it("finds the reversal of an original", () => {
    expect(reversalLinkOf(original, [original, mirror])).toEqual({
      kind: "reversed",
      by: { id: "b", grnNo: "GRN-2" },
    });
  });
  it("finds the original of a reversal", () => {
    expect(reversalLinkOf(mirror, [original, mirror])).toEqual({
      kind: "reversal",
      of: { id: "a", grnNo: "GRN-1" },
    });
  });
  it("is none for an unreversed receipt", () => {
    expect(reversalLinkOf(original, [original])).toEqual({ kind: "none" });
  });
});

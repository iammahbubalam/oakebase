import { describe, expect, it } from "vitest";
import { toGoodsReceiptDetail, toGoodsReceiptRow, type GoodsReceipt } from "./mappers";

const sampleReceipt: GoodsReceipt = {
  id: "grn-1",
  organizationId: "org-1",
  branchId: "br-1",
  branchCode: "BR-MAIN",
  warehouseId: "wh-1",
  warehouseCode: "WH-MAIN",
  supplierId: "sup-1",
  supplierCode: "SUP-001",
  supplierName: "Acme Supplies",
  purchaseOrderId: "po-1",
  grnNo: "GRN-2026-0001",
  reversalOfId: null,
  occurredAt: "2026-10-06T10:00:00Z",
  memo: "Stock received in good order",
  createdAt: "2026-10-06T10:00:00Z",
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
      batchId: "batch-1",
      quantity: "50.0000",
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
    expect(row.warehouseCode).toBe("WH-MAIN");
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

  it("maps GoodsReceipt to GoodsReceiptDetail", () => {
    const detail = toGoodsReceiptDetail(sampleReceipt);
    expect(detail).toEqual(sampleReceipt);
  });
});

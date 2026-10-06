import { describe, expect, it } from "vitest";
import { toPurchaseOrderDetail, toPurchaseOrderRow, type PurchaseOrder } from "./mappers";

const sampleView: PurchaseOrder = {
  id: "0192a000-0000-7000-8000-000000000001",
  organizationId: "org-1",
  branchId: "br-1",
  branchCode: "BR-MAIN",
  supplierId: "sup-1",
  supplierCode: "SUP-001",
  supplierName: "Acme Supplies",
  poNo: "PO-2026-0001",
  status: "DRAFT",
  occurredAt: "2026-10-06T10:00:00Z",
  memo: "Urgent replenishment",
  lines: [
    {
      id: "line-1",
      lineNo: 1,
      productId: "prod-1",
      productCode: "P-100",
      productName: "Raw Sugar",
      uomId: "uom-1",
      uomCode: "KG",
      orderedQuantity: "10.0000",
      receivedQuantity: "0.0000",
      unitCost: "50.0000",
      taxCodeId: null,
    },
  ],
  version: 1,
};

describe("purchasing orders mappers", () => {
  it("maps PurchaseOrder to PurchaseOrderRow", () => {
    const row = toPurchaseOrderRow(sampleView);
    expect(row.id).toBe(sampleView.id);
    expect(row.code).toBe("PO-2026-0001");
    expect(row.supplierName).toBe("Acme Supplies");
    expect(row.status).toBe("DRAFT");
    expect(row.orderDate).toBe("2026-10-06T10:00:00Z");
    expect(row.totalAmount).toBe("500.0000");
  });

  it("maps PurchaseOrder to PurchaseOrderDetail", () => {
    const detail = toPurchaseOrderDetail(sampleView);
    expect(detail).toEqual(sampleView);
  });
});

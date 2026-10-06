import { describe, expect, it } from "vitest";
import { SO_STATUS, toSalesOrderDetail, toSalesOrderRow, type SalesOrder } from "./mappers";

const sampleSalesOrder: SalesOrder = {
  id: "so-1",
  organizationId: "org-1",
  branchId: "br-1",
  branchCode: "BR-MAIN",
  warehouseId: "wh-1",
  warehouseCode: "WH-MAIN",
  customerId: "cust-1",
  customerCode: "CUST-001",
  customerName: "Global Superstore",
  orderNo: "SO-2026-0001",
  status: "CONFIRMED",
  occurredAt: "2026-10-06T10:00:00Z",
  scheduledFor: "2026-10-10",
  memo: "Standard weekly order",
  sourceTemplateId: null,
  version: 1,
  lines: [
    {
      id: "line-1",
      lineNo: 1,
      productId: "prod-1",
      productCode: "P-100",
      productName: "Sugar",
      uomId: "uom-1",
      uomCode: "KG",
      orderedQuantity: "100.0000",
      deliveredQuantity: "0.0000",
      unitPrice: "2.5000",
      enteredQuantity: "100.0000",
      enteredUnitPrice: "2.5000",
      lineTotal: "250.0000",
    },
  ],
};

describe("sales orders mappers", () => {
  it("maps SalesOrder to SalesOrderRow", () => {
    const row = toSalesOrderRow(sampleSalesOrder);
    expect(row.id).toBe("so-1");
    expect(row.orderNo).toBe("SO-2026-0001");
    expect(row.customerName).toBe("Global Superstore");
    expect(row.warehouseCode).toBe("WH-MAIN");
    expect(row.totalAmount).toBe("250.0000");
    expect(row.status).toBe("CONFIRMED");
  });

  it("maps SalesOrder to SalesOrderDetail", () => {
    const detail = toSalesOrderDetail(sampleSalesOrder);
    expect(detail).toEqual(sampleSalesOrder);
  });

  it("has metadata for all order statuses", () => {
    expect(SO_STATUS.DRAFT.label).toBe("Draft");
    expect(SO_STATUS.CONFIRMED.label).toBe("Confirmed");
    expect(SO_STATUS.DELIVERED.label).toBe("Delivered");
    expect(SO_STATUS.CANCELLED.label).toBe("Cancelled");
  });
});

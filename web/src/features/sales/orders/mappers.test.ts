import { describe, expect, it } from "vitest";
import { SO_STATUS, salesOrderLineUnits, toSalesOrderRow, type SalesOrder } from "./mappers";

const sampleSalesOrder: SalesOrder = {
  id: "so-1",
  organizationId: "org-1",
  createdBy: null,
  locationId: "wh-1",
  locationCode: "WH-MAIN",
  orgUnitId: null,
  customerId: "cust-1",
  customerCode: "CUST-001",
  customerName: "Global Superstore",
  deliveryPoint: null,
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
      baseUomId: "u-base",
      baseUomCode: "KG",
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
    expect(row.locationCode).toBe("WH-MAIN");
    expect(row.totalAmount).toBe("250.0000");
    expect(row.status).toBe("CONFIRMED");
  });

  it("has metadata for all order statuses", () => {
    expect(SO_STATUS.DRAFT.label).toBe("Draft");
    expect(SO_STATUS.CONFIRMED.label).toBe("Confirmed");
    expect(SO_STATUS.DELIVERED.label).toBe("Delivered");
    expect(SO_STATUS.CANCELLED.label).toBe("Cancelled");
  });
});

describe("how an order line reads", () => {
  const cartonLine = {
    productId: "p-soda",
    uomCode: "CTN",
    baseUomId: "u-base",
    baseUomCode: "CTN",
    orderedQuantity: "24.000000",
    deliveredQuantity: "12.000000",
    enteredQuantity: "2.000000",
    enteredUnitPrice: "500.0000",
    unitPrice: "41.6667",
  } as unknown as SalesOrder["lines"][number];

  it("a carton line is 2 CTN at the carton price, with the 24 pieces beside it — not '24 CTN'", () => {
    expect(salesOrderLineUnits(cartonLine, { "p-soda": "pcs" })).toEqual({
      enteredQuantity: "2.000000",
      enteredUnit: "CTN",
      enteredUnitPrice: "500.0000",
      baseQuantity: "24.000000",
      baseUnit: "pcs",
      deliveredQuantity: "12.000000",
    });
  });

  it("a base-unit line shows no second quantity, and its unit is its own", () => {
    const line = { ...cartonLine, uomCode: "pcs", orderedQuantity: "5.000000", enteredQuantity: "5.000000" };
    expect(salesOrderLineUnits(line, {})).toMatchObject({ baseQuantity: null, baseUnit: "pcs" });
  });

  it("an unreadable base unit gives the base quantity with no unit, never the carton's", () => {
    expect(salesOrderLineUnits(cartonLine, {})).toMatchObject({ baseQuantity: "24.000000", baseUnit: "" });
  });
});

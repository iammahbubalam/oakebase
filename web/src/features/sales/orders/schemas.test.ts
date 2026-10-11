import { describe, expect, it } from "vitest";
import { unpricedLineNumbers } from "./commands";
import {
  priceLineSchema,
  salesOrderFormDefaults,
  salesOrderFormSchema,
  salesOrderFormTotal,
  salesOrderLineAmount,
  toCreateSalesOrderRequest,
  type SalesOrderFormValues,
} from "./schemas";

const valid = (): SalesOrderFormValues => ({
  customerId: "c-1",
  warehouseId: "wh-1",
  branchId: "b-1",
  occurredAt: "2026-10-10T13:36",
  memo: "",
  lines: [{ productId: "p-1", uomId: "", quantity: "5", unitPrice: "70.5", priceSource: "" }],
});

describe("sales order form", () => {
  it("starts with one empty line, the single warehouse and branch chosen, the organization's clock", () => {
    const d = salesOrderFormDefaults(
      { branchId: "b-1", warehouseId: "wh-1", customerId: "c-9" },
      "Asia/Dhaka",
    );
    expect(d).toMatchObject({ branchId: "b-1", warehouseId: "wh-1", customerId: "c-9" });
    expect(d.lines).toHaveLength(1);
    expect(d.occurredAt).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/);
  });

  it("accepts a normal order; a line without a price is refused (the backend would refuse it: SALES.PRICE_REQUIRED)", () => {
    expect(salesOrderFormSchema.safeParse(valid()).success).toBe(true);
    const unpriced = valid();
    unpriced.lines[0] = { ...unpriced.lines[0]!, unitPrice: "" };
    const result = salesOrderFormSchema.safeParse(unpriced);
    expect(result.success).toBe(false);
    expect(result.error!.issues.find((i) => i.path.join(".") === "lines.0.unitPrice")?.message).toMatch(
      /Enter the price/,
    );
  });

  it("needs customer, warehouse, branch and at least one line", () => {
    for (const field of ["customerId", "warehouseId", "branchId"] as const) {
      expect(salesOrderFormSchema.safeParse({ ...valid(), [field]: "" }).success).toBe(false);
    }
    const none = salesOrderFormSchema.safeParse({ ...valid(), lines: [] });
    expect(none.error!.issues[0]!.message).toBe("Add at least one product.");
  });

  it.each([
    ["quantity", "0"],
    ["quantity", "-2"],
    ["quantity", "1.1234567"],
    ["quantity", ""],
    ["unitPrice", "abc"],
    ["unitPrice", "1.12345"],
    ["unitPrice", "-1"],
  ])("refuses a line with %s %j", (field, value) => {
    const values = valid();
    values.lines[0] = { ...values.lines[0]!, [field]: value };
    expect(salesOrderFormSchema.safeParse(values).success).toBe(false);
  });

  it("line amounts and the total are exact and count only priced lines", () => {
    expect(salesOrderLineAmount({ quantity: "3", unitPrice: "0.1" })).toBe("0.3000");
    expect(salesOrderLineAmount({ quantity: "3", unitPrice: "" })).toBeNull();
    expect(
      salesOrderFormTotal([
        { productId: "a", uomId: "", quantity: "3", unitPrice: "0.1", priceSource: "" },
        { productId: "b", uomId: "", quantity: "9", unitPrice: "", priceSource: "" },
        { productId: "c", uomId: "", quantity: "2", unitPrice: "10", priceSource: "" },
      ]),
    ).toBe("20.3000");
  });

  it("the request: base unit per product, full scale, zone instant", () => {
    const values = valid();
    values.lines.push({ productId: "p-2", uomId: "", quantity: "1.5", unitPrice: "9", priceSource: "NONE" });
    const request = toCreateSalesOrderRequest(values, "org-1", "Asia/Dhaka", (id) => `uom-${id}`);
    expect(request.occurredAt).toBe("2026-10-10T07:36:00.000Z");
    expect(request.lines).toEqual([
      { productId: "p-1", uomId: "uom-p-1", quantity: "5.000000", unitPrice: "70.5000" },
      { productId: "p-2", uomId: "uom-p-2", quantity: "1.500000", unitPrice: "9.0000" },
    ]);
  });
});

describe("pricing a line and what blocks confirming", () => {
  it("the price must be a number with at most 4 decimals", () => {
    expect(priceLineSchema.safeParse({ unitPrice: "12.5" }).success).toBe(true);
    for (const bad of ["", "abc", "1.12345", "-3"])
      expect(priceLineSchema.safeParse({ unitPrice: bad }).success).toBe(false);
  });

  it("unpriced line numbers are reported in order", () => {
    expect(
      unpricedLineNumbers([
        { lineNo: 1, unitPrice: "10.0000" },
        { lineNo: 2, unitPrice: null },
        { lineNo: 3, unitPrice: null },
      ]),
    ).toEqual([2, 3]);
    expect(unpricedLineNumbers([{ lineNo: 1, unitPrice: "1.0000" }])).toEqual([]);
  });
});

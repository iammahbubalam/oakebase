import { describe, expect, it } from "vitest";
import { salesOrderLineTotal, salesOrderTotal, type SalesOrder } from "./mappers";

type Line = SalesOrder["lines"][number];
const line = (over: Partial<Line>): Line =>
  ({ orderedQuantity: "1.000000", unitPrice: null, lineTotal: null, ...over }) as unknown as Line;

describe("sales order totals", () => {
  it("uses the backend's line total when it sent one", () => {
    expect(
      salesOrderLineTotal(line({ lineTotal: "175.0000", unitPrice: "70.0000", orderedQuantity: "2.500000" })),
    ).toBe("175.0000");
  });

  it("otherwise multiplies exactly", () => {
    expect(salesOrderLineTotal(line({ orderedQuantity: "3.000000", unitPrice: "0.1000" }))).toBe("0.3000");
  });

  it("an unpriced draft line has no total and counts as nothing", () => {
    expect(salesOrderLineTotal(line({}))).toBeNull();
    expect(salesOrderTotal([line({}), line({ orderedQuantity: "2.000000", unitPrice: "10.0000" })])).toBe(
      "20.0000",
    );
    expect(salesOrderTotal([])).toBe("0.0000");
  });
});

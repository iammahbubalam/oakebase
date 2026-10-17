import { describe, expect, it } from "vitest";
import {
  openingRowValue,
  openingStockDefaults,
  openingStockSchema,
  openingTotal,
  toOpeningRequests,
  type OpeningStockValues,
} from "./schemas";

const valid = (): OpeningStockValues => ({
  locationId: "shop",
  occurredAt: "2026-10-01T09:00",
  rows: [
    { productId: "p1", batchId: "", quantity: "10", unitCost: "40" },
    { productId: "p2", batchId: "b1", quantity: "4.5", unitCost: "0" },
  ],
});
const issue = (v: OpeningStockValues, path: string) =>
  openingStockSchema.safeParse(v).error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("opening stock sheet", () => {
  it("starts with one empty row and the organization's clock", () => {
    const d = openingStockDefaults("Asia/Dhaka", "shop");
    expect(d.rows).toHaveLength(1);
    expect(d.locationId).toBe("shop");
    expect(d.occurredAt).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/);
  });

  it("accepts a good sheet; free stock (cost 0) is allowed", () => {
    expect(openingStockSchema.safeParse(valid()).success).toBe(true);
  });

  it("the cost is required — a missing cost would open the stock at nothing", () => {
    const v = valid();
    v.rows[0]!.unitCost = "";
    expect(issue(v, "rows.0.unitCost")).toMatch(/Enter what one unit cost/);
  });

  it("quantity above zero, product chosen, place chosen, at least one row", () => {
    const zero = valid();
    zero.rows[0]!.quantity = "0";
    expect(issue(zero, "rows.0.quantity")).toMatch(/above 0/);
    const none = valid();
    none.rows[0]!.productId = "";
    expect(issue(none, "rows.0.productId")).toBe("Choose a product.");
    expect(issue({ ...valid(), locationId: "" }, "locationId")).toBe("Choose the place.");
    expect(openingStockSchema.safeParse({ ...valid(), rows: [] }).success).toBe(false);
  });

  it("the same product and batch twice is refused on the second row", () => {
    const v = valid();
    v.rows.push({ ...v.rows[0]! });
    expect(issue(v, "rows.2.productId")).toBe("This product (and batch) is already on the sheet.");
  });

  it("the same product in two batches is fine", () => {
    const v = valid();
    v.rows.push({ productId: "p2", batchId: "b2", quantity: "1", unitCost: "5" });
    expect(openingStockSchema.safeParse(v).success).toBe(true);
  });
});

describe("what each row sends and is worth", () => {
  it("one stock-in adjustment per row, reason OPENING_BALANCE, full scale, the sheet's place and moment", () => {
    const requests = toOpeningRequests(valid(), "Asia/Dhaka");
    expect(requests).toHaveLength(2);
    expect(requests[0]).toMatchObject({
      locationId: "shop",
      productId: "p1",
      quantity: "10.000000",
      unitCost: "40.0000",
      reasonCode: "OPENING_BALANCE",
      occurredAt: "2026-10-01T03:00:00.000Z",
    });
    expect(requests[1]).toMatchObject({ batchId: "b1", quantity: "4.500000", unitCost: "0.0000" });
  });

  it("a row's value and the total are exact decimals", () => {
    expect(openingRowValue({ quantity: "3", unitCost: "0.1" })).toBe("0.3000");
    expect(openingRowValue({ quantity: "", unitCost: "5" })).toBeNull();
    expect(openingTotal(valid().rows)).toBe("400.0000");
    expect(openingTotal([{ quantity: "0.000001", unitCost: "9999999999.9999" }])).toBe("10000.0000");
  });
});

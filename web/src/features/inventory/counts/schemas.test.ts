import { describe, expect, it } from "vitest";
import type { StockCount } from "./mappers";
import {
  countSheetDefaults,
  countSheetSchema,
  countedRows,
  emptySheetLine,
  openCountFormDefaults,
  openCountFormSchema,
  toOpenCountRequest,
  toReplaceLinesRequest,
  type CountSheetValues,
} from "./schemas";

const row = (over: Partial<CountSheetValues["lines"][number]> = {}) => ({
  ...emptySheetLine({ id: "p-1", code: "MILK", name: "Milk" }),
  ...over,
});
const sheet = (...lines: CountSheetValues["lines"]): CountSheetValues => ({ lines });
const issue = (values: CountSheetValues, path: string) =>
  countSheetSchema.safeParse(values).error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("opening a count", () => {
  it("needs a place and a time; starts from the books by default", () => {
    expect(openCountFormDefaults("Asia/Dhaka")).toMatchObject({ locationId: "", prefill: "ALL_STOCKED" });
    const values = { ...openCountFormDefaults("Asia/Dhaka", "shop"), countedAt: "2026-10-16T14:00" };
    expect(openCountFormSchema.safeParse(values).success).toBe(true);
    expect(openCountFormSchema.safeParse({ ...values, locationId: "" }).error?.issues[0]?.message).toBe(
      "Choose the place to count.",
    );
  });

  it("the request says where, when (the zone's instant) and how the sheet starts", () => {
    const request = toOpenCountRequest(
      { locationId: "shop", countedAt: "2026-10-16T14:00", memo: " month end ", prefill: "NONE" },
      "Asia/Dhaka",
    );
    expect(request).toEqual({
      locationId: "shop",
      countedAt: "2026-10-16T08:00:00.000Z",
      memo: "month end",
      prefill: "NONE",
      lines: undefined,
    });
  });
});

describe("the sheet", () => {
  it("a blank is allowed (not counted yet); a quantity must be a number up to 6 decimals", () => {
    expect(countSheetSchema.safeParse(sheet(row())).success).toBe(true);
    expect(countSheetSchema.safeParse(sheet(row({ countedQuantity: "0" }))).success).toBe(true);
    expect(issue(sheet(row({ countedQuantity: "-1" })), "lines.0.countedQuantity")).toMatch(
      /Enter what was counted/,
    );
    expect(issue(sheet(row({ countedQuantity: "1.1234567" })), "lines.0.countedQuantity")).toMatch(
      /Enter what was counted/,
    );
  });

  it("a unit cost is a money amount or blank", () => {
    expect(issue(sheet(row({ unitCost: "abc" })), "lines.0.unitCost")).toMatch(/Enter a cost/);
    expect(countSheetSchema.safeParse(sheet(row({ unitCost: "42.5" }))).success).toBe(true);
  });

  it("the same product and batch twice is refused on the second row; another batch is fine", () => {
    expect(issue(sheet(row(), row()), "lines.1.productId")).toBe("This product is already on the sheet.");
    expect(countSheetSchema.safeParse(sheet(row({ batchId: "b1" }), row({ batchId: "b2" }))).success).toBe(
      true,
    );
  });

  it("counts the rows that carry a count — zero included, blank not", () => {
    expect(
      countedRows(
        sheet(
          row({ countedQuantity: "0" }),
          row({ productId: "p-2" }),
          row({ productId: "p-3", countedQuantity: "4" }),
        ),
      ),
    ).toBe(2);
  });
});

describe("the request that replaces the sheet", () => {
  it("sends every row; a blank stays uncounted (no quantity at all), zero is sent as zero", () => {
    const request = toReplaceLinesRequest(
      sheet(
        row({ countedQuantity: "" }),
        row({ productId: "p-2", countedQuantity: "0" }),
        row({ productId: "p-3", countedQuantity: "4.5" }),
      ),
    );
    expect(request.lines).toHaveLength(3);
    expect(request.lines[0]?.countedQuantity).toBeUndefined();
    expect(request.lines[1]?.countedQuantity).toBe("0.000000");
    expect(request.lines[2]?.countedQuantity).toBe("4.500000");
  });

  it("a reason travels only with a counted row; a cost only when typed, at full scale; batch only when there is one", () => {
    const request = toReplaceLinesRequest(
      sheet(
        row({ reason: "THEFT" }), // not counted: the reason is dropped
        row({ productId: "p-2", countedQuantity: "3", reason: "DAMAGE", unitCost: "12.5", batchId: "b1" }),
        row({ productId: "p-3", countedQuantity: "3" }),
      ),
    );
    expect(request.lines[0]).toMatchObject({ reason: undefined, unitCost: undefined, batchId: undefined });
    expect(request.lines[1]).toMatchObject({ reason: "DAMAGE", unitCost: "12.5000", batchId: "b1" });
    expect(request.lines[2]?.reason).toBeUndefined();
    expect(request.countedAt).toBeUndefined();
  });
});

describe("the sheet as the server holds it", () => {
  const count = {
    bookQuantityVisible: true,
    lines: [
      {
        id: "1",
        lineNo: 1,
        productId: "p-1",
        productCode: "MILK",
        productName: "Milk",
        batchId: "b1",
        countedQuantity: "7.000000",
        unitCost: null,
        reason: "DAMAGE",
        expectedQuantity: "10.000000",
        variance: "-3.000000",
        varianceValue: "-120.0000",
      },
      {
        id: "2",
        lineNo: 2,
        productId: "p-2",
        productCode: "GHEE",
        productName: "Ghee",
        batchId: null,
        countedQuantity: null,
        unitCost: null,
        reason: null,
        expectedQuantity: "4.000000",
        variance: null,
        varianceValue: null,
      },
    ],
  } as unknown as StockCount;

  it("keeps uncounted rows blank (not zero), trims quantities, and carries the books' figure at full scale for the maths", () => {
    const { lines } = countSheetDefaults(count, new Map([["b1", "BATCH-7"]]));
    expect(lines[0]).toMatchObject({
      countedQuantity: "7",
      expected: "10.000000",
      batchLabel: "BATCH-7",
      reason: "DAMAGE",
    });
    expect(lines[1]).toMatchObject({ countedQuantity: "", expected: "4.000000", batchId: "" });
  });

  it("the backend's 'no batch' marker becomes no batch at all — never a batch the person has to name", () => {
    const withMarker = {
      ...count,
      lines: [{ ...count.lines[0]!, batchId: "00000000-0000-0000-0000-000000000000" }],
    } as StockCount;
    expect(countSheetDefaults(withMarker).lines[0]).toMatchObject({ batchId: "", batchLabel: "" });
  });

  it("a blind count carries no figure at all", () => {
    const blind = {
      ...count,
      bookQuantityVisible: false,
      lines: count.lines.map((l) => ({ ...l, expectedQuantity: null })),
    } as StockCount;
    expect(countSheetDefaults(blind).lines.every((l) => l.expected === "")).toBe(true);
  });
});

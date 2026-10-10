import { describe, expect, it } from "vitest";
import { parseSearchParams } from "@/lib/url/search-params";
import { MOVEMENT_FILTERS } from "./movements/schemas";
import { STOCK_FILTERS, toStockFilters } from "./stock/schemas";

describe("movement ledger URL filters", () => {
  it("an empty URL is valid — the page must open (it crashed before 2026-10-10)", () => {
    expect(parseSearchParams(MOVEMENT_FILTERS, {})).toEqual({});
  });

  it("keeps good values, drops a malformed reason instead of failing", () => {
    expect(
      parseSearchParams(MOVEMENT_FILTERS, { reasonCode: "DAMAGE", from: "2026-10-01", productId: "p-1" }),
    ).toEqual({ reasonCode: "DAMAGE", from: "2026-10-01", productId: "p-1" });
    expect(parseSearchParams(MOVEMENT_FILTERS, { reasonCode: "NOT_A_REASON" })).toEqual({});
  });

  it("an empty or repeated parameter reads as not set / its first value", () => {
    expect(parseSearchParams(MOVEMENT_FILTERS, { from: "" })).toEqual({});
    expect(parseSearchParams(MOVEMENT_FILTERS, { productId: ["a", "b"] })).toEqual({ productId: "a" });
  });
});

describe("stock on hand URL filters", () => {
  it("includeEmpty is true only for the exact value", () => {
    expect(toStockFilters(parseSearchParams(STOCK_FILTERS, { includeEmpty: "true" })).includeEmpty).toBe(
      true,
    );
    expect(toStockFilters(parseSearchParams(STOCK_FILTERS, { includeEmpty: "maybe" })).includeEmpty).toBe(
      false,
    );
    expect(toStockFilters(parseSearchParams(STOCK_FILTERS, {})).includeEmpty).toBe(false);
  });
});

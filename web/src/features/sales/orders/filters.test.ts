import { describe, expect, it } from "vitest";
import { parseSearchParams } from "@/lib/url/search-params";
import { SALES_ORDER_FILTERS } from "./schemas";

describe("sales orders URL filters", () => {
  it("accepts a real status and ignores a bogus one instead of sending it to the backend", () => {
    expect(parseSearchParams(SALES_ORDER_FILTERS, { status: "DRAFT" })).toEqual({ status: "DRAFT" });
    expect(parseSearchParams(SALES_ORDER_FILTERS, { status: "BOGUS" })).toEqual({});
  });

  it("drops unknown parameters — and the filters the endpoint does not take (customer, dates)", () => {
    expect(
      parseSearchParams(SALES_ORDER_FILTERS, {
        evil: "1",
        customerId: "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d",
        from: "2026-10-01",
      }),
    ).toEqual({});
    expect(
      parseSearchParams(SALES_ORDER_FILTERS, { warehouseId: "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d" }),
    ).toEqual({ warehouseId: "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d" });
  });
});

import { describe, expect, it } from "vitest";
import { parseSearchParams } from "@/lib/url/search-params";
import { SALES_ORDER_FILTERS } from "./schemas";

describe("sales orders URL filters", () => {
  it("accepts a real status and ignores a bogus one instead of sending it to the backend", () => {
    expect(parseSearchParams(SALES_ORDER_FILTERS, { status: "DRAFT" })).toEqual({ status: "DRAFT" });
    expect(parseSearchParams(SALES_ORDER_FILTERS, { status: "BOGUS" })).toEqual({});
  });

  it("drops unknown parameters", () => {
    expect(parseSearchParams(SALES_ORDER_FILTERS, { evil: "1", customerId: "c-1" })).toEqual({
      customerId: "c-1",
    });
  });
});

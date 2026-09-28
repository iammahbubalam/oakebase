import { describe, expect, it } from "vitest";
import { formatRate, toTaxCodeRow, type TaxCodeView } from "./mappers";

const view: TaxCodeView = {
  id: "t1",
  code: "VAT15",
  name: "VAT 15%",
  rate: "15.00",
  priceInclusive: false,
  inputAccountId: "a1",
  outputAccountId: null,
  status: "ACTIVE",
  version: 1,
};

describe("tax codes", () => {
  it("keeps the accounts so an edit does not clear them", () => {
    expect(toTaxCodeRow(view)).toMatchObject({ inputAccountId: "a1", outputAccountId: null, version: 1 });
  });

  it("shows rates as percentages without trailing zeros", () => {
    expect(formatRate("15.00")).toBe("15%");
    expect(formatRate("7.50")).toBe("7.5%");
    expect(formatRate("0.00")).toBe("0%");
  });
});

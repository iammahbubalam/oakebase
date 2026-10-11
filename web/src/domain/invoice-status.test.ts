import { describe, expect, it } from "vitest";
import { INVOICE_STATUS_FILTERS, INVOICE_STATUS_OPTIONS, invoiceStatusQuery } from "./invoice-status";

describe("invoice status filter", () => {
  it("the backend gets a one-item list, or nothing when no status is chosen", () => {
    expect(invoiceStatusQuery("NOT_INVOICED")).toEqual(["NOT_INVOICED"]);
    expect(invoiceStatusQuery(undefined)).toBeUndefined();
  });
  it("offers exactly the statuses it parses", () => {
    expect(INVOICE_STATUS_OPTIONS.map((o) => o.value)).toEqual([...INVOICE_STATUS_FILTERS]);
  });
});

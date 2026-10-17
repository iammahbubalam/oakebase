import { describe, expect, it } from "vitest";
import { parseSearchParams } from "@/lib/url/search-params";
import { DIRECT_PURCHASE_FILTERS } from "./direct/schemas";
import { INVOICE_FILTERS } from "./invoices/schemas";
import { PO_FILTERS } from "./orders/schemas";
import { PAYMENT_FILTERS } from "./payments/schemas";
import { RECEIPT_FILTERS } from "./receipts/schemas";

describe("purchasing list URL filters", () => {
  it("purchase orders: a real status passes, a bogus one is ignored (it was cast and sent to the backend)", () => {
    expect(parseSearchParams(PO_FILTERS, { status: "APPROVED" })).toEqual({ status: "APPROVED" });
    expect(parseSearchParams(PO_FILTERS, { status: "BOGUS" })).toEqual({});
    expect(parseSearchParams(PO_FILTERS, { q: "PO-7", supplierId: "nope" })).toEqual({ q: "PO-7" });
  });

  it.each([
    [
      "receipts",
      RECEIPT_FILTERS,
      ["q", "locationId", "orgUnitId", "supplierId", "purchaseOrderId", "from", "to", "invoiceStatus"],
    ],
    ["invoices", INVOICE_FILTERS, ["q", "supplierId", "from", "to", "paymentStatus"]],
    ["payments", PAYMENT_FILTERS, ["q", "supplierId", "from", "to"]],
    [
      "direct purchases",
      DIRECT_PURCHASE_FILTERS,
      ["q", "supplierId", "locationId", "orgUnitId", "from", "to", "paymentStatus"],
    ],
  ])("%s accept their backend filters and nothing else", (_name, fields, names) => {
    expect(Object.keys(fields).sort()).toEqual([...names].sort());
    const raw = Object.fromEntries(
      names.map((n) => [
        n,
        n === "from" || n === "to"
          ? "2026-10-01"
          : n === "paymentStatus"
            ? "UNPAID"
            : n === "invoiceStatus"
              ? "NOT_INVOICED"
              : n === "q"
                ? "GRN-0042"
                : "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d",
      ]),
    );
    expect(parseSearchParams(fields, { ...raw, other: "y" })).toEqual(raw);
    expect(parseSearchParams(fields, {})).toEqual({});
  });
});

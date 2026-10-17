import { describe, expect, it } from "vitest";
import { CUSTOMER_RECEIPT_FILTERS } from "./sales/receipts/schemas";
import { DELIVERY_FILTERS } from "./sales/deliveries/schemas";
import { SALES_INVOICE_FILTERS } from "./sales/invoices/schemas";
import { SALES_ORDER_FILTERS } from "./sales/orders/schemas";
import { DIRECT_PURCHASE_FILTERS } from "./purchasing/direct/schemas";
import { INVOICE_FILTERS } from "./purchasing/invoices/schemas";
import { PO_FILTERS } from "./purchasing/orders/schemas";
import { PAYMENT_FILTERS } from "./purchasing/payments/schemas";
import { RECEIPT_FILTERS } from "./purchasing/receipts/schemas";
import { parseSearchParams } from "@/lib/url/search-params";

/** F-009: every one of the nine document lists can be searched by number; the text is the server's to judge, only its bounds are checked here. */
const LISTS = {
  "sales orders": SALES_ORDER_FILTERS,
  deliveries: DELIVERY_FILTERS,
  "sales invoices": SALES_INVOICE_FILTERS,
  "customer receipts": CUSTOMER_RECEIPT_FILTERS,
  "purchase orders": PO_FILTERS,
  "goods receipts": RECEIPT_FILTERS,
  "supplier invoices": INVOICE_FILTERS,
  "supplier payments": PAYMENT_FILTERS,
  "direct purchases": DIRECT_PURCHASE_FILTERS,
} as const;

describe.each(Object.entries(LISTS))("%s list: ?q=", (_name, filters) => {
  const parse = (q: string | string[] | undefined) =>
    (parseSearchParams(filters as never, { q }) as { q?: string }).q;

  it("reads the text trimmed", () => {
    expect(parse("  SO-0042 ")).toBe("SO-0042");
  });

  it("an empty, blank or over-long text reads as no search (the server would answer 400 for 101 characters)", () => {
    expect(parse("")).toBeUndefined();
    expect(parse("   ")).toBeUndefined();
    expect(parse("x".repeat(101))).toBeUndefined();
    expect(parse("x".repeat(100))).toBe("x".repeat(100));
  });

  it("is sent as typed: % and _ are the server's to treat as plain characters", () => {
    expect(parse("100%_off")).toBe("100%_off");
  });
});

describe("narrowing by party", () => {
  it("sales orders by customer and purchase orders by supplier read an id, and ignore anything else", () => {
    const id = "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d";
    expect(
      (parseSearchParams(SALES_ORDER_FILTERS, { customerId: id }) as { customerId?: string }).customerId,
    ).toBe(id);
    expect(
      (parseSearchParams(SALES_ORDER_FILTERS, { customerId: "nope" }) as { customerId?: string }).customerId,
    ).toBeUndefined();
    expect((parseSearchParams(PO_FILTERS, { supplierId: id }) as { supplierId?: string }).supplierId).toBe(
      id,
    );
    expect(
      (parseSearchParams(PO_FILTERS, { supplierId: "nope" }) as { supplierId?: string }).supplierId,
    ).toBeUndefined();
  });
});

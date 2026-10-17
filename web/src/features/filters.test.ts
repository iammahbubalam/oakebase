import { describe, expect, it } from "vitest";
import { parseSearchParams, type SearchParamFields } from "@/lib/url/search-params";
import { MOVEMENT_FILTERS } from "./inventory/movements/schemas";
import { STOCK_FILTERS } from "./inventory/stock/schemas";
import { DIRECT_PURCHASE_FILTERS } from "./purchasing/direct/schemas";
import { INVOICE_FILTERS } from "./purchasing/invoices/schemas";
import { PAYMENT_FILTERS } from "./purchasing/payments/schemas";
import { RECEIPT_FILTERS } from "./purchasing/receipts/schemas";
import { STATEMENT_FILTERS } from "./purchasing/statement/schemas";
import { DELIVERY_FILTERS } from "./sales/deliveries/schemas";
import { SALES_INVOICE_FILTERS } from "./sales/invoices/schemas";
import { SALES_ORDER_FILTERS } from "./sales/orders/schemas";
import { CUSTOMER_RECEIPT_FILTERS } from "./sales/receipts/schemas";

/**
 * Rule D4 for every list and ledger at once: whatever is in the URL, the page parses it to "unfiltered",
 * never to a value the backend refuses (a 400 became an error page with no way back).
 */
const ALL: Record<string, SearchParamFields> = {
  MOVEMENT_FILTERS,
  STOCK_FILTERS,
  DIRECT_PURCHASE_FILTERS,
  INVOICE_FILTERS,
  PAYMENT_FILTERS,
  RECEIPT_FILTERS,
  STATEMENT_FILTERS,
  DELIVERY_FILTERS,
  SALES_INVOICE_FILTERS,
  SALES_ORDER_FILTERS,
  CUSTOMER_RECEIPT_FILTERS,
};

const GARBAGE = ["garbage", "2026-02-30", "abc", "<script>", "../../etc", "9".repeat(200), "%00"];

describe.each(Object.entries(ALL))("%s", (_name, fields) => {
  it.each(GARBAGE)("treats %j as not set in every parameter", (value) => {
    // `q` is free text: any text is a search (the server judges it), so it is not part of the "garbage reads as unset" rule.
    const raw = Object.fromEntries(
      Object.keys(fields)
        .filter((key) => key !== "q")
        .map((key) => [key, value]),
    );
    const parsed = parseSearchParams(fields, raw) as Record<string, unknown>;
    expect(Object.values(parsed).filter((v) => v !== undefined)).toEqual([]);
  });

  it("an empty URL is unfiltered", () => {
    const parsed = parseSearchParams(fields, {}) as Record<string, unknown>;
    expect(Object.values(parsed).filter((v) => v !== undefined)).toEqual([]);
  });
});

it("a date parameter only ever holds a plain date, so the server can turn it into an instant", () => {
  for (const [name, fields] of Object.entries(ALL)) {
    for (const key of ["from", "to"]) {
      if (!(key in fields)) continue;
      const kept = parseSearchParams(fields, { [key]: "2026-10-01T10:00:00Z" }) as Record<string, unknown>;
      expect(kept[key], `${name}.${key}`).toBeUndefined();
    }
  }
});

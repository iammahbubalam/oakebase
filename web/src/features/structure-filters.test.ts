import { describe, expect, it } from "vitest";
import { parseSearchParams } from "@/lib/url/search-params";
import { DIRECT_PURCHASE_FILTERS } from "./purchasing/direct/schemas";
import { RECEIPT_FILTERS } from "./purchasing/receipts/schemas";
import { DELIVERY_FILTERS } from "./sales/deliveries/schemas";
import { SALES_INVOICE_FILTERS } from "./sales/invoices/schemas";
import { SALES_ORDER_FILTERS } from "./sales/orders/schemas";
import { CUSTOMER_RECEIPT_FILTERS } from "./sales/receipts/schemas";

/** Every document list narrows by one place or by one org unit (and everything beneath it) — in the URL, malformed values ignored (D4). */
const LISTS = {
  "sales orders": SALES_ORDER_FILTERS,
  deliveries: DELIVERY_FILTERS,
  "sales invoices": SALES_INVOICE_FILTERS,
  "customer receipts": CUSTOMER_RECEIPT_FILTERS,
  "goods receipts": RECEIPT_FILTERS,
  "direct purchases": DIRECT_PURCHASE_FILTERS,
} as const;
const ID = "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d";

describe("place and org unit filters", () => {
  it.each(Object.entries(LISTS))(
    "%s accept a place and an org unit, and ignore anything that is not an id",
    (_name, fields) => {
      expect(parseSearchParams(fields, { locationId: ID, orgUnitId: ID })).toMatchObject({
        locationId: ID,
        orgUnitId: ID,
      });
      const bad = parseSearchParams(fields, { locationId: "nope", orgUnitId: "../../etc" });
      expect(bad.locationId).toBeUndefined();
      expect(bad.orgUnitId).toBeUndefined();
    },
  );
});

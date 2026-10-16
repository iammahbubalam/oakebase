import { describe, expect, it } from "vitest";
import { parseSearchParams } from "@/lib/url/search-params";
import {
  canInvoiceDeliveryStatus,
  salesInvoiceTotal,
  toInvoiceableDelivery,
  type InvoiceableLine,
} from "./mappers";
import {
  SALES_INVOICE_FILTERS,
  salesInvoiceFormDefaults,
  salesInvoiceFormSchema,
  salesInvoiceFormTotal,
  salesInvoiceLineAmount,
  toRecordSalesInvoiceRequest,
  type SalesInvoiceFormValues,
} from "./schemas";
import type { Delivery } from "../deliveries/mappers";

const line = (over: Partial<InvoiceableLine> = {}): InvoiceableLine => ({
  id: "d-1",
  productCode: "MILK",
  productName: "Milk",
  uomCode: "L",
  quantity: "10.000000",
  delivered: "10.000000",
  unitPrice: "70.0000",
  ...over,
});
const lines = [line(), line({ id: "d-2", quantity: "2.500000", unitPrice: "0.1000" })];
const schema = salesInvoiceFormSchema(lines.map((l) => l.quantity));
const valid = (): SalesInvoiceFormValues => salesInvoiceFormDefaults(lines, "Asia/Dhaka");
const issue = (values: SalesInvoiceFormValues, path: string) =>
  schema.safeParse(values).error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("sales invoice form", () => {
  it("is pre-filled from the delivery: delivered quantity at the order's price", () => {
    expect(valid().lines).toEqual([
      { deliveryLineId: "d-1", quantity: "10", unitPrice: "70" },
      { deliveryLineId: "d-2", quantity: "2.5", unitPrice: "0.1" },
    ]);
    expect(schema.safeParse(valid()).success).toBe(true);
  });

  it("refuses billing more than is still unbilled, on that row", () => {
    const values = valid();
    values.lines[1] = { ...values.lines[1]!, quantity: "2.500001" };
    expect(issue(values, "lines.1.quantity")).toBe("Only 2.5 is still unbilled.");
  });

  it("a billed row needs a valid price; an unbilled row does not", () => {
    const values = valid();
    values.lines[0] = { ...values.lines[0]!, unitPrice: "abc" };
    expect(issue(values, "lines.0.unitPrice")).toMatch(/Enter the price/);
    values.lines[0] = { ...values.lines[0]!, quantity: "", unitPrice: "" };
    expect(schema.safeParse(values).success).toBe(true);
  });

  it("billing nothing at all is refused", () => {
    const none = valid();
    none.lines = none.lines.map((l) => ({ ...l, quantity: "0" }));
    expect(issue(none, "lines")).toBe("Bill at least one line.");
  });

  it("the request takes customer and place from the delivery, sends only billed rows with the shown price at full scale", () => {
    const values = { ...valid(), occurredAt: "2026-10-10T13:36" };
    values.lines[1] = { ...values.lines[1]!, quantity: "" };
    const request = toRecordSalesInvoiceRequest(
      values,
      { customerId: "c-1", locationId: "wh-1", lines: [{ unitPrice: "70.0000" }, { unitPrice: "5.0000" }] },
      "org-1",
      "Asia/Dhaka",
    );
    expect(request).toMatchObject({
      organizationId: "org-1",
      customerId: "c-1",
      locationId: "wh-1",
      occurredAt: "2026-10-10T07:36:00.000Z",
    });
    // The price is the order's own, unchanged: it is not sent, so the backend bills the exact quote.
    expect(request.lines).toEqual([{ deliveryLineId: "d-1", quantity: "10.000000" }]);
  });

  it("a changed price is sent (per base unit); an unchanged one is not — 3 dozen at 100 must bill 300, not 36 x 8.3333", () => {
    const delivery = {
      customerId: "c-1",
      locationId: "wh-1",
      lines: [{ unitPrice: "8.3333" }, { unitPrice: "5.0000" }],
    };
    const values = { ...valid(), occurredAt: "2026-10-10T13:36" };
    values.lines = [
      { deliveryLineId: "d-1", quantity: "36", unitPrice: "8.3333" },
      { deliveryLineId: "d-2", quantity: "2", unitPrice: "6" },
    ];
    const { lines } = toRecordSalesInvoiceRequest(values, delivery, "org-1", "UTC");
    expect(lines[0]).toEqual({ deliveryLineId: "d-1", quantity: "36.000000" });
    expect(lines[1]).toEqual({ deliveryLineId: "d-2", quantity: "2.000000", unitPrice: "6.0000" });
  });

  it("line amounts and the total are exact and count only billed rows", () => {
    expect(salesInvoiceLineAmount({ deliveryLineId: "a", quantity: "3", unitPrice: "0.1" })).toBe("0.3000");
    expect(salesInvoiceLineAmount({ deliveryLineId: "a", quantity: "", unitPrice: "9" })).toBeNull();
    expect(
      salesInvoiceFormTotal([
        { deliveryLineId: "a", quantity: "3", unitPrice: "0.1" },
        { deliveryLineId: "b", quantity: "", unitPrice: "99" },
        { deliveryLineId: "c", quantity: "2", unitPrice: "10" },
      ]),
    ).toBe("20.3000");
    expect(salesInvoiceTotal([{ quantity: "3.000000", unitPrice: "0.1000" }])).toBe("0.3000");
  });
});

describe("the delivery an invoice is for", () => {
  it("takes each line's price from the order and flags a reversal", () => {
    const view = {
      id: "dl-1",
      deliveryNo: "DLV-1",
      customerId: "c-1",
      customerName: "Shop",
      locationId: "wh-1",
      warehouseCode: "WH-A",
      occurredAt: "2026-10-10T08:00:00Z",
      reversalOfId: null,
      invoiceStatus: "PARTIALLY_INVOICED",
      lines: [
        {
          id: "x-1",
          salesOrderLineId: "ol-1",
          productCode: "M",
          productName: "Milk",
          uomCode: "L",
          quantity: "4.000000",
          billedQuantity: "1.500000",
        },
        {
          id: "x-2",
          salesOrderLineId: "ol-2",
          productCode: "G",
          productName: "Ghee",
          uomCode: "pcs",
          quantity: "2.000000",
          billedQuantity: "2.000000",
        },
      ],
    } as unknown as Delivery;
    const delivery = toInvoiceableDelivery(view, (id) => (id === "ol-1" ? "70.0000" : "0.0000"), {});
    // What is offered is what is still unbilled: 4 delivered − 1.5 already invoiced; a fully billed line is not offered.
    expect(delivery.lines).toHaveLength(1);
    expect(delivery.lines[0]).toMatchObject({
      id: "x-1",
      quantity: "2.500000",
      delivered: "4.000000",
      unitPrice: "70.0000",
    });
    expect(delivery.isReversal).toBe(false);
    expect(delivery.invoiceStatus).toBe("PARTIALLY_INVOICED");
  });

  it("only a delivery not yet or only partly invoiced can be billed", () => {
    expect(canInvoiceDeliveryStatus("NOT_INVOICED")).toBe(true);
    expect(canInvoiceDeliveryStatus("PARTIALLY_INVOICED")).toBe(true);
    expect(canInvoiceDeliveryStatus("INVOICED")).toBe(false);
    expect(canInvoiceDeliveryStatus("NOT_BILLABLE")).toBe(false);
  });
});

describe("sales invoices URL filters", () => {
  it("accept the backend's filters only", () => {
    expect(
      parseSearchParams(SALES_INVOICE_FILTERS, {
        customerId: "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d",
        other: "x",
      }),
    ).toEqual({
      customerId: "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d",
    });
  });
});

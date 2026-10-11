import { describe, expect, it } from "vitest";
import type { InvoiceableLine } from "./mappers";
import {
  INVOICE_ERROR_FIELDS,
  invoiceFormDefaults,
  invoiceFormSchema,
  invoiceFormTotal,
  invoiceLineAmount,
  toRecordSupplierInvoiceRequest,
  type SupplierInvoiceFormValues,
} from "./schemas";

const line = (over: Partial<InvoiceableLine> = {}): InvoiceableLine => ({
  id: "g-1",
  productCode: "TEA",
  productName: "Tea",
  uomCode: "pack",
  quantity: "10.000000",
  received: "10.000000",
  unitCost: "50.0000",
  ...over,
});
const lines = [line(), line({ id: "g-2", quantity: "2.500000", unitCost: "70.0000" })];
const schema = invoiceFormSchema(lines.map((l) => l.quantity));
const valid = (over: Partial<SupplierInvoiceFormValues> = {}): SupplierInvoiceFormValues => ({
  ...invoiceFormDefaults(lines, "Asia/Dhaka"),
  supplierInvoiceNo: "DRT-2291",
  ...over,
});
const issue = (values: SupplierInvoiceFormValues, path: string) =>
  schema.safeParse(values).error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("supplier invoice form", () => {
  it("is pre-filled from the receipt: every line at the received quantity and cost, dated today", () => {
    const defaults = invoiceFormDefaults(lines, "Asia/Dhaka");
    expect(defaults.lines).toEqual([
      { goodsReceiptLineId: "g-1", quantity: "10", unitCost: "50" },
      { goodsReceiptLineId: "g-2", quantity: "2.5", unitCost: "70" },
    ]);
    expect(defaults.invoiceDate).toMatch(/^\d{4}-\d{2}-\d{2}$/);
    expect(defaults.supplierInvoiceNo).toBe("");
  });

  it("needs the supplier's invoice number", () => {
    expect(schema.safeParse(valid()).success).toBe(true);
    expect(schema.safeParse(valid({ supplierInvoiceNo: "  " })).success).toBe(false);
  });

  it("refuses billing more than is still unbilled, on that row", () => {
    const values = valid();
    values.lines[1] = { ...values.lines[1]!, quantity: "2.500001" };
    expect(issue(values, "lines.1.quantity")).toBe("Only 2.5 is still unbilled.");
  });

  it("a row left empty or 0 is simply not billed; billing nothing at all is refused", () => {
    const some = valid();
    some.lines[1] = { ...some.lines[1]!, quantity: "0" };
    expect(schema.safeParse(some).success).toBe(true);
    const none = valid();
    none.lines = none.lines.map((l) => ({ ...l, quantity: "" }));
    expect(issue(none, "lines")).toBe("Bill at least one line.");
  });

  it("the due date cannot precede the invoice date; empty is fine (supplier terms)", () => {
    expect(issue(valid({ invoiceDate: "2026-10-10", dueDate: "2026-10-09" }), "dueDate")).toMatch(
      /before the invoice date/,
    );
    expect(schema.safeParse(valid({ invoiceDate: "2026-10-10", dueDate: "2026-10-10" })).success).toBe(true);
    expect(schema.safeParse(valid({ dueDate: "" })).success).toBe(true);
  });

  it("the request takes supplier and branch from the receipt and sends only billed rows at full scale", () => {
    const values = valid({ occurredAt: "2026-10-10T13:36", dueDate: "2026-11-10" });
    values.lines[0] = { ...values.lines[0]!, quantity: "4", unitCost: "50.5" };
    values.lines[1] = { ...values.lines[1]!, quantity: "" };
    const request = toRecordSupplierInvoiceRequest(
      values,
      { branchId: "b-1", supplierId: "s-1" },
      "org-1",
      "Asia/Dhaka",
    );
    expect(request).toMatchObject({
      organizationId: "org-1",
      branchId: "b-1",
      supplierId: "s-1",
      supplierInvoiceNo: "DRT-2291",
      dueDate: "2026-11-10",
      occurredAt: "2026-10-10T07:36:00.000Z",
    });
    expect(request.lines).toEqual([
      { goodsReceiptLineId: "g-1", quantity: "4.000000", unitCost: "50.5000", taxCodeId: undefined },
    ]);
  });

  it("line and invoice totals are exact and count only billed rows", () => {
    expect(invoiceLineAmount({ goodsReceiptLineId: "a", quantity: "3", unitCost: "0.1" })).toBe("0.3000");
    expect(invoiceLineAmount({ goodsReceiptLineId: "a", quantity: "", unitCost: "9" })).toBeNull();
    expect(
      invoiceFormTotal([
        { goodsReceiptLineId: "a", quantity: "3", unitCost: "0.1" },
        { goodsReceiptLineId: "b", quantity: "", unitCost: "99" },
        { goodsReceiptLineId: "c", quantity: "2", unitCost: "10" },
      ]),
    ).toBe("20.3000");
  });
});

describe("refusals the backend gives for a receipt that cannot be billed", () => {
  it("a reversed receipt is explained on the lines (the sales twin has the same message)", () => {
    expect(INVOICE_ERROR_FIELDS["PURCHASING.GRN_LINE_NOT_INVOICEABLE"]).toMatchObject({
      field: "lines",
      message: expect.stringMatching(/reversed/),
    });
  });
});

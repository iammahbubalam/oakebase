import { describe, expect, it } from "vitest";
import type { SalesInvoice } from "../invoices/mappers";
import { isOwed, toReceivableInvoice } from "./mappers";
import {
  customerReceiptFormDefaults,
  customerReceiptFormSchema,
  toRecordCustomerReceiptRequest,
} from "./schemas";

const OUTSTANDING = "682.0000";
const schema = customerReceiptFormSchema(OUTSTANDING);
const valid = {
  amount: "100",
  paymentMethod: "CASH" as const,
  reference: "",
  occurredAt: "2026-10-10T13:36",
  memo: "",
};
const message = (values: object) =>
  schema.safeParse(values).error?.issues.find((i) => i.path.join(".") === "amount")?.message;

describe("customer receipt form", () => {
  it("is pre-filled with the whole outstanding balance", () => {
    expect(customerReceiptFormDefaults(OUTSTANDING, "Asia/Dhaka").amount).toBe("682");
  });

  it("accepts a part payment and the full balance", () => {
    expect(schema.safeParse(valid).success).toBe(true);
    expect(schema.safeParse({ ...valid, amount: "682" }).success).toBe(true);
  });

  it.each(["0", "0.0000", "-5", "abc", "", "1.23456"])("refuses the amount %j", (amount) => {
    expect(schema.safeParse({ ...valid, amount }).success).toBe(false);
  });

  it("refuses more than is owed and says how much is", () => {
    expect(message({ ...valid, amount: "682.0001" })).toBe("At most 682 is still owed.");
  });

  it("the request takes customer, place and invoice from the invoice, the amount at full scale, the zone's instant", () => {
    const request = toRecordCustomerReceiptRequest(
      valid,
      { id: "inv-1", customerId: "c-1", locationId: "wh-1" },
      "org-1",
      "Asia/Dhaka",
    );
    expect(request).toMatchObject({
      organizationId: "org-1",
      locationId: "wh-1",
      customerId: "c-1",
      paidDocumentType: "SALES_INVOICE",
      paidDocumentId: "inv-1",
      amount: "100.0000",
      occurredAt: "2026-10-10T07:36:00.000Z",
    });
  });
});

describe("receivable invoices", () => {
  const invoice = (outstanding: string) =>
    ({
      id: "i",
      invoiceNo: "SI-1",
      customerId: "c",
      customerName: "S",
      locationId: "wh",
      occurredAt: "2026-10-01T00:00:00Z",
      amountOutstanding: outstanding,
    }) as unknown as SalesInvoice;

  it("only what is still owed counts as open", () => {
    expect(isOwed(toReceivableInvoice(invoice("300.0000")))).toBe(true);
    expect(isOwed(toReceivableInvoice(invoice("0.0000")))).toBe(false);
  });
});

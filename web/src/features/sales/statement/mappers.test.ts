import { describe, expect, it } from "vitest";
import { customerStatementHref, toCustomerStatementRow, type CustomerStatementLine } from "./mappers";

const invoice: CustomerStatementLine = {
  occurredAt: "2026-10-01T10:00:00Z",
  documentType: "SALES_INVOICE",
  documentId: "inv-1",
  reference: "JE-000012",
  amount: "4200.0000",
  amountOutstanding: "1200.0000",
  settledDocumentType: null,
  settledDocumentId: null,
  runningBalance: "500.0000",
};
const receipt: CustomerStatementLine = {
  ...invoice,
  documentType: "RECEIPT",
  documentId: "rec-1",
  reference: "JE-000013",
  amount: "3000.0000",
  amountOutstanding: null,
  settledDocumentType: "SALES_INVOICE",
  settledDocumentId: "inv-1",
  runningBalance: "200.0000",
};

describe("customer statement mappers", () => {
  it("an invoice is a document with what is still unpaid; a receipt is a settlement", () => {
    expect(toCustomerStatementRow(invoice, "acme")).toMatchObject({
      documentLabel: "Sales invoice",
      isSettlement: false,
      amountOutstanding: "1200.0000",
    });
    expect(toCustomerStatementRow(receipt, "acme")).toMatchObject({
      documentLabel: "Customer receipt",
      isSettlement: true,
      amountOutstanding: null,
    });
  });

  it("links each row to its document in the organization", () => {
    expect(customerStatementHref("acme", "SALES_INVOICE", "inv-1")).toBe("/acme/sales/invoices/inv-1");
    expect(customerStatementHref("acme", "RECEIPT", "rec-1")).toBe("/acme/sales/receipts/rec-1");
  });

  it("an unknown document type is shown as it is, without a link", () => {
    const row = toCustomerStatementRow({ ...invoice, documentType: "ADJUSTMENT" }, "acme");
    expect(row.documentLabel).toBe("ADJUSTMENT");
    expect(row.href).toBeNull();
  });

  it("a reversal row is labelled, carries the backend's balance and links to the invoice it reversed", () => {
    const reversal: CustomerStatementLine = {
      ...invoice,
      documentType: "REVERSAL",
      documentId: "rev-1",
      reference: "JE-000020",
      amount: "4200.0000",
      amountOutstanding: null,
      settledDocumentType: "SALES_INVOICE",
      settledDocumentId: "inv-1",
      runningBalance: "0.0000",
    };
    expect(toCustomerStatementRow(reversal, "acme")).toMatchObject({
      documentLabel: "Reversal",
      href: "/acme/sales/invoices/inv-1",
      runningBalance: "0.0000",
    });
    expect(
      toCustomerStatementRow({ ...reversal, settledDocumentType: null, settledDocumentId: null }, "acme")
        .href,
    ).toBeNull();
  });
});

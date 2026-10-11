import { describe, expect, it } from "vitest";
import { getStatementDocumentHref, toSupplierStatementRow, type SupplierStatementLine } from "./mappers";

const sampleInvoiceLine: SupplierStatementLine = {
  occurredAt: "2026-10-01T10:00:00Z",
  documentType: "SUPPLIER_INVOICE",
  documentId: "inv-1",
  reference: "INV-001",
  amount: "500.0000",
  amountOutstanding: "500.0000",
  settledDocumentType: null,
  settledDocumentId: null,
  runningBalance: "500.0000",
};

const samplePaymentLine: SupplierStatementLine = {
  occurredAt: "2026-10-05T14:00:00Z",
  documentType: "SUPPLIER_PAYMENT",
  documentId: "pay-1",
  reference: "SPAY-001",
  amount: "-500.0000",
  amountOutstanding: null,
  settledDocumentType: "SUPPLIER_INVOICE",
  settledDocumentId: "inv-1",
  runningBalance: "200.0000",
};

describe("supplier statement mappers", () => {
  it("maps invoice statement line", () => {
    const row = toSupplierStatementRow(sampleInvoiceLine);
    expect(row.documentType).toBe("SUPPLIER_INVOICE");
    expect(row.documentLabel).toBe("Supplier invoice");
    expect(row.reference).toBe("INV-001");
    expect(row.amount).toBe("500.0000");
    expect(row.amountOutstanding).toBe("500.0000");
    expect(row.href("demo")).toBe("/demo/purchasing/invoices/inv-1");
  });

  it("maps payment statement line", () => {
    const row = toSupplierStatementRow(samplePaymentLine);
    expect(row.documentType).toBe("SUPPLIER_PAYMENT");
    expect(row.documentLabel).toBe("Supplier payment");
    expect(row.reference).toBe("SPAY-001");
    expect(row.amount).toBe("-500.0000");
    expect(row.href("demo")).toBe("/demo/purchasing/payments/pay-1");
  });

  it("generates correct hrefs for direct purchase", () => {
    expect(getStatementDocumentHref("demo", "DIRECT_PURCHASE", "dp-1")).toBe("/demo/purchasing/direct/dp-1");
  });
});

describe("settlements", () => {
  it("a payment is a settlement; an invoice and a direct purchase are not", () => {
    expect(toSupplierStatementRow({ ...sampleInvoiceLine, documentType: "PAYMENT" }).isSettlement).toBe(true);
    expect(
      toSupplierStatementRow({ ...sampleInvoiceLine, documentType: "SUPPLIER_PAYMENT" }).isSettlement,
    ).toBe(true);
    expect(toSupplierStatementRow(sampleInvoiceLine).isSettlement).toBe(false);
    expect(
      toSupplierStatementRow({ ...sampleInvoiceLine, documentType: "DIRECT_PURCHASE" }).isSettlement,
    ).toBe(false);
  });
});

describe("reversal rows", () => {
  it("are labelled, keep the backend's balance and link to the document they reversed", () => {
    const row = toSupplierStatementRow({
      ...sampleInvoiceLine,
      documentType: "REVERSAL",
      documentId: "rev-1",
      reference: "JE-000020",
      amountOutstanding: null,
      settledDocumentType: "SUPPLIER_INVOICE",
      settledDocumentId: "inv-1",
      runningBalance: "0.0000",
    });
    expect(row.documentLabel).toBe("Reversal");
    expect(row.runningBalance).toBe("0.0000");
    expect(row.isSettlement).toBe(false);
    expect(row.href("acme")).toBe("/acme/purchasing/invoices/inv-1");
  });

  it("an unknown document type is shown as it is and does not crash", () => {
    const row = toSupplierStatementRow({ ...sampleInvoiceLine, documentType: "SOMETHING_NEW" });
    expect(row.documentLabel).toBe("SOMETHING_NEW");
    expect(row.href("acme")).toBeNull();
  });
});

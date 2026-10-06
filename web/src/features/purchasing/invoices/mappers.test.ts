import { describe, expect, it } from "vitest";
import { toSupplierInvoiceDetail, toSupplierInvoiceRow, type SupplierInvoice } from "./mappers";

const sampleInvoice: SupplierInvoice = {
  id: "inv-1",
  organizationId: "org-1",
  branchId: "br-1",
  branchCode: "BR-MAIN",
  supplierId: "sup-1",
  supplierCode: "SUP-001",
  supplierName: "Acme Supplies",
  invoiceNo: "SINV-2026-0001",
  supplierInvoiceNo: "INV-99882",
  invoiceDate: "2026-10-06",
  dueDate: "2026-11-06",
  occurredAt: "2026-10-06T10:00:00Z",
  memo: "Raw materials invoice",
  createdAt: "2026-10-06T10:00:00Z",
  paymentStatus: "UNPAID",
  amountOutstanding: "1000.0000",
  lines: [
    {
      id: "line-1",
      lineNo: 1,
      goodsReceiptLineId: "grn-line-1",
      productId: "p-1",
      productCode: "P-100",
      productName: "Sugar",
      quantity: "20.0000",
      unitCost: "50.0000",
      taxCodeId: null,
      taxRate: "0.0000",
      priceInclusive: false,
      taxAmount: "0.0000",
    },
  ],
};

describe("supplier invoices mappers", () => {
  it("maps SupplierInvoice to SupplierInvoiceRow", () => {
    const row = toSupplierInvoiceRow(sampleInvoice);
    expect(row.id).toBe("inv-1");
    expect(row.invoiceNo).toBe("SINV-2026-0001");
    expect(row.supplierInvoiceNo).toBe("INV-99882");
    expect(row.supplierName).toBe("Acme Supplies");
    expect(row.totalAmount).toBe("1000.0000");
    expect(row.amountOutstanding).toBe("1000.0000");
    expect(row.paymentStatus).toBe("UNPAID");
  });

  it("maps SupplierInvoice to SupplierInvoiceDetail", () => {
    const detail = toSupplierInvoiceDetail(sampleInvoice);
    expect(detail).toEqual(sampleInvoice);
  });
});

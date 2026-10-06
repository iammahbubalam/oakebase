import { describe, expect, it } from "vitest";
import {
  PAYMENT_METHOD_LABELS,
  PAID_DOCUMENT_LABELS,
  toSupplierPaymentDetail,
  toSupplierPaymentRow,
  type SupplierPayment,
} from "./mappers";

const samplePayment: SupplierPayment = {
  id: "pay-1",
  organizationId: "org-1",
  branchId: "br-1",
  branchCode: "BR-MAIN",
  supplierId: "sup-1",
  supplierCode: "SUP-001",
  supplierName: "Acme Supplies",
  paymentNo: "SPAY-2026-0001",
  amount: "500.0000",
  paymentMethod: "BANK_TRANSFER",
  reference: "TXN-88771",
  occurredAt: "2026-10-06T12:00:00Z",
  memo: "Advance payment",
  createdAt: "2026-10-06T12:00:00Z",
  paidDocumentType: "SUPPLIER_INVOICE",
  paidDocumentId: "inv-1",
};

describe("supplier payments mappers", () => {
  it("maps SupplierPayment to SupplierPaymentRow", () => {
    const row = toSupplierPaymentRow(samplePayment);
    expect(row.id).toBe("pay-1");
    expect(row.paymentNo).toBe("SPAY-2026-0001");
    expect(row.supplierName).toBe("Acme Supplies");
    expect(row.amount).toBe("500.0000");
    expect(row.paymentMethod).toBe("BANK_TRANSFER");
    expect(row.paymentMethodLabel).toBe("Bank transfer");
    expect(row.reference).toBe("TXN-88771");
    expect(row.paidDocumentType).toBe("SUPPLIER_INVOICE");
  });

  it("maps SupplierPayment to SupplierPaymentDetail", () => {
    const detail = toSupplierPaymentDetail(samplePayment);
    expect(detail).toEqual(samplePayment);
  });

  it("has labels for methods and documents", () => {
    expect(PAYMENT_METHOD_LABELS.CASH).toBe("Cash");
    expect(PAYMENT_METHOD_LABELS.BANK_TRANSFER).toBe("Bank transfer");
    expect(PAID_DOCUMENT_LABELS.SUPPLIER_INVOICE).toBe("Supplier invoice");
    expect(PAID_DOCUMENT_LABELS.DIRECT_PURCHASE).toBe("Direct purchase");
  });
});

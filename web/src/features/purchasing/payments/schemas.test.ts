import { describe, expect, it } from "vitest";
import { directPurchaseToPayable, invoiceToPayable, isOpen } from "./mappers";
import { paymentFormDefaults, supplierPaymentFormSchema, toRecordSupplierPaymentRequest } from "./schemas";
import type { DirectPurchase } from "../direct/mappers";
import type { SupplierInvoice } from "../invoices/mappers";

const OUTSTANDING = "1250.5000";
const schema = supplierPaymentFormSchema(OUTSTANDING);
const valid = {
  amount: "250.50",
  paymentMethod: "BANK_TRANSFER" as const,
  reference: "",
  occurredAt: "2026-10-10T13:36",
  memo: "",
};
const messageFor = (values: object, path: string) =>
  schema.safeParse(values).error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("supplier payment form", () => {
  it("is pre-filled with the whole outstanding balance, in the form people type it", () => {
    expect(paymentFormDefaults(OUTSTANDING, "Asia/Dhaka").amount).toBe("1250.5");
  });

  it("accepts a part payment and the full balance", () => {
    expect(schema.safeParse(valid).success).toBe(true);
    expect(schema.safeParse({ ...valid, amount: "1250.5" }).success).toBe(true);
  });

  it.each(["0", "0.0000", "-5", "abc", "", "1.23456"])(
    "refuses the amount %j (the survivor of the audit's mutation check)",
    (amount) => {
      expect(schema.safeParse({ ...valid, amount }).success).toBe(false);
    },
  );

  it("refuses more than is still owed, one cent over included, and says how much is owed", () => {
    expect(messageFor({ ...valid, amount: "1250.5001" }, "amount")).toBe("At most 1250.5 is still owed.");
    expect(schema.safeParse({ ...valid, amount: "99999" }).success).toBe(false);
  });

  it("the request takes supplier, branch and document from the document, the amount at full scale, the zone's instant", () => {
    const request = toRecordSupplierPaymentRequest(
      valid,
      { type: "DIRECT_PURCHASE", id: "d-1", supplierId: "s-1", branchId: "b-1" },
      "org-1",
      "Asia/Dhaka",
    );
    expect(request).toMatchObject({
      organizationId: "org-1",
      branchId: "b-1",
      supplierId: "s-1",
      paidDocumentType: "DIRECT_PURCHASE",
      paidDocumentId: "d-1",
      amount: "250.5000",
      occurredAt: "2026-10-10T07:36:00.000Z",
    });
  });
});

describe("payable documents", () => {
  const invoice = {
    id: "i-1",
    invoiceNo: "INV-1",
    supplierId: "s-1",
    supplierName: "S",
    branchId: "b-1",
    occurredAt: "2026-10-01T00:00:00Z",
    amountOutstanding: "300.0000",
  } as unknown as SupplierInvoice;
  const direct = {
    id: "d-1",
    referenceNo: "DP-1",
    supplierId: "s-2",
    supplierName: "T",
    branchId: "b-2",
    occurredAt: "2026-10-02T00:00:00Z",
    amountOutstanding: "0.0000",
  } as unknown as DirectPurchase;

  it("maps both kinds to one shape", () => {
    expect(invoiceToPayable(invoice)).toMatchObject({
      type: "SUPPLIER_INVOICE",
      number: "INV-1",
      outstanding: "300.0000",
    });
    expect(directPurchaseToPayable(direct)).toMatchObject({
      type: "DIRECT_PURCHASE",
      number: "DP-1",
      branchId: "b-2",
    });
  });

  it("only what is still owed counts as open", () => {
    expect(isOpen(invoiceToPayable(invoice))).toBe(true);
    expect(isOpen(directPurchaseToPayable(direct))).toBe(false);
  });
});

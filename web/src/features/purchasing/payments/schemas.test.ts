import { describe, expect, it } from "vitest";
import { paymentFormDefaults, supplierPaymentFormSchema, toRecordSupplierPaymentRequest } from "./schemas";

const valid = {
  branchId: "b-1",
  supplierId: "s-1",
  paidDocumentType: "SUPPLIER_INVOICE" as const,
  paidDocumentId: "d-1",
  amount: "250.50",
  paymentMethod: "BANK_TRANSFER" as const,
  reference: "",
  occurredAt: "2026-10-10T13:36",
  memo: "",
};

describe("supplier payment form", () => {
  it("accepts a normal payment", () => {
    expect(supplierPaymentFormSchema.safeParse(valid).success).toBe(true);
  });

  it.each(["0", "0.0000", "-5", "abc", "", "1.23456"])("refuses the amount %j", (amount) => {
    expect(supplierPaymentFormSchema.safeParse({ ...valid, amount }).success).toBe(false);
  });

  it("requires the document being paid", () => {
    expect(supplierPaymentFormSchema.safeParse({ ...valid, paidDocumentId: "" }).success).toBe(false);
  });

  it("defaults the business time to the organization's clock", () => {
    const defaults = paymentFormDefaults("b-1", undefined, undefined, undefined, undefined, "Asia/Dhaka");
    expect(defaults.occurredAt).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/);
  });

  it("sends the amount at full scale and the time as an instant in the organization's zone", () => {
    const request = toRecordSupplierPaymentRequest(valid, "org-1", "Asia/Dhaka");
    expect(request.amount).toBe("250.5000");
    expect(request.occurredAt).toBe("2026-10-10T07:36:00.000Z"); // 13:36 Dhaka
    expect(request.organizationId).toBe("org-1");
  });
});

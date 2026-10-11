import { describe, expect, it } from "vitest";
import {
  amountPaidNow,
  quickSaleFormDefaults,
  quickSaleFormSchema,
  toQuickSaleRequest,
  type QuickSaleFormValues,
} from "./schemas";

const line = (quantity: string, unitPrice: string, productId = "p-1") => ({
  productId,
  uomId: "",
  quantity,
  unitPrice,
  priceSource: "CATALOG",
});
const valid = (over: Partial<QuickSaleFormValues> = {}): QuickSaleFormValues => ({
  ...quickSaleFormDefaults({ branchId: "b-1", warehouseId: "w-1" }, "Asia/Dhaka"),
  customerId: "c-1",
  occurredAt: "2026-10-10T13:36",
  lines: [line("3", "0.1"), line("2", "10", "p-2")],
  ...over,
});
const issue = (values: QuickSaleFormValues, path: string) =>
  quickSaleFormSchema.safeParse(values).error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("quick sale form", () => {
  it("an existing customer with a priced line is valid", () => {
    expect(quickSaleFormSchema.safeParse(valid()).success).toBe(true);
  });

  it("an existing customer must be chosen; a new one needs a name and a phone", () => {
    expect(issue(valid({ customerId: "" }), "customerId")).toBe("Choose the customer.");
    const fresh = valid({ customerMode: "NEW", customerId: "" });
    expect(issue(fresh, "newName")).toBe("Enter the customer's name.");
    expect(issue(fresh, "newPhone")).toBe("Enter the customer's phone number.");
    expect(
      quickSaleFormSchema.safeParse({ ...fresh, newName: "Walk-in", newPhone: "01711000999" }).success,
    ).toBe(true);
  });

  it("a part payment must be above 0 and not above the sale", () => {
    // 3 × 0.1 + 2 × 10 = 20.3
    expect(issue(valid({ payMode: "PART", amountPaidNow: "" }), "amountPaidNow")).toMatch(/Enter the amount/);
    expect(issue(valid({ payMode: "PART", amountPaidNow: "0" }), "amountPaidNow")).toMatch(
      /Enter the amount/,
    );
    expect(issue(valid({ payMode: "PART", amountPaidNow: "20.3001" }), "amountPaidNow")).toBe(
      "The sale is only 20.3.",
    );
    expect(valid({ payMode: "PART", amountPaidNow: "20.3" })).toBeTruthy();
    expect(issue(valid({ payMode: "PART", amountPaidNow: "20.3" }), "amountPaidNow")).toBeUndefined();
    expect(issue(valid({ payMode: "PART", amountPaidNow: "5" }), "amountPaidNow")).toBeUndefined();
  });

  it("the amount typed under 'Not paid' or 'Paid in full' is ignored", () => {
    expect(issue(valid({ payMode: "NONE", amountPaidNow: "garbage" }), "amountPaidNow")).toBeUndefined();
    expect(issue(valid({ payMode: "FULL", amountPaidNow: "garbage" }), "amountPaidNow")).toBeUndefined();
  });

  it("every line needs a quantity and a price", () => {
    const unpriced = valid({ lines: [line("1", "")] });
    expect(issue(unpriced, "lines.0.unitPrice")).toMatch(/price per unit/);
  });
});

describe("what is paid now", () => {
  it("is the exact total, the typed part, or nothing", () => {
    const lines = [line("3", "0.1"), line("2", "10", "p-2")];
    expect(amountPaidNow("FULL", "", lines)).toBe("20.3000");
    expect(amountPaidNow("PART", "5.5", lines)).toBe("5.5000");
    expect(amountPaidNow("NONE", "5", lines)).toBeNull();
  });

  it("a part that is not a valid amount yet is nothing (the live line must not throw while typing)", () => {
    expect(amountPaidNow("PART", "", [])).toBeNull();
    expect(amountPaidNow("PART", "5.", [])).toBeNull();
    expect(amountPaidNow("PART", "abc", [])).toBeNull();
  });
});

describe("the quick sale request", () => {
  const uomOf = (id: string) => (id === "p-1" ? "u-l" : "u-pcs");

  it("existing customer, paid in full: customerId only, full-scale lines, the exact total, method and reference", () => {
    const request = toQuickSaleRequest(
      valid({ payMode: "FULL", paymentMethod: "MOBILE_BANKING", reference: " TX-1 " }),
      "org-1",
      "Asia/Dhaka",
      uomOf,
    );
    expect(request).toMatchObject({
      organizationId: "org-1",
      branchId: "b-1",
      warehouseId: "w-1",
      customerId: "c-1",
      newCustomer: undefined,
      occurredAt: "2026-10-10T07:36:00.000Z",
      amountPaidNow: "20.3000",
      paymentMethod: "MOBILE_BANKING",
      reference: "TX-1",
    });
    expect(request.lines).toEqual([
      { productId: "p-1", uomId: "u-l", quantity: "3.000000", unitPrice: "0.1000" },
      { productId: "p-2", uomId: "u-pcs", quantity: "2.000000", unitPrice: "10.0000" },
    ]);
  });

  it("new customer, on account: newCustomer only, and no payment fields at all", () => {
    const request = toQuickSaleRequest(
      valid({
        customerMode: "NEW",
        customerId: "c-stale",
        newName: " Walk-in ",
        newPhone: " 01711000999 ",
        newPriceCategory: "KHUCHRA",
        payMode: "NONE",
        paymentMethod: "CHEQUE",
        reference: "ignored",
      }),
      "org-1",
      null,
      uomOf,
    );
    expect(request.customerId).toBeUndefined();
    expect(request.newCustomer).toEqual({ name: "Walk-in", phone: "01711000999", priceCategory: "KHUCHRA" });
    expect(request.amountPaidNow).toBeUndefined();
    expect(request.paymentMethod).toBeUndefined();
    expect(request.reference).toBeUndefined();
  });

  it("part payment sends the typed amount at full scale", () => {
    const request = toQuickSaleRequest(
      valid({ payMode: "PART", amountPaidNow: "5.5" }),
      "org-1",
      null,
      uomOf,
    );
    expect(request.amountPaidNow).toBe("5.5000");
  });
});

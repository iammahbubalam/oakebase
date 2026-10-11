import { describe, expect, it } from "vitest";
import {
  poFormDefaults,
  purchaseOrderFormSchema,
  purchaseOrderFormTotal,
  purchaseOrderLineAmount,
  toCreatePurchaseOrderRequest,
  type PurchaseOrderFormValues,
} from "./schemas";

const valid = (): PurchaseOrderFormValues => ({
  branchId: "b-1",
  supplierId: "s-1",
  occurredAt: "2026-10-10T13:36",
  memo: "",
  lines: [{ productId: "p-1", uomId: "", quantity: "10", unitCost: "50.5" }],
});

describe("purchase order form", () => {
  it("starts with one empty line, the branch given, and the organization's clock", () => {
    const defaults = poFormDefaults("b-1", "Asia/Dhaka", "s-9");
    expect(defaults.lines).toHaveLength(1);
    expect(defaults).toMatchObject({ branchId: "b-1", supplierId: "s-9" });
    expect(defaults.occurredAt).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/);
  });

  it("accepts a normal order", () => {
    expect(purchaseOrderFormSchema.safeParse(valid()).success).toBe(true);
  });

  it("needs a supplier, a branch and at least one line", () => {
    expect(purchaseOrderFormSchema.safeParse({ ...valid(), supplierId: "" }).success).toBe(false);
    expect(purchaseOrderFormSchema.safeParse({ ...valid(), branchId: "" }).success).toBe(false);
    const none = purchaseOrderFormSchema.safeParse({ ...valid(), lines: [] });
    expect(none.success).toBe(false);
    expect(none.error!.issues[0]!.message).toBe("Add at least one product.");
  });

  it.each([
    ["quantity", "0"],
    ["quantity", "-1"],
    ["quantity", "1.1234567"],
    ["quantity", ""],
    ["unitCost", "abc"],
    ["unitCost", "1.12345"],
    ["unitCost", ""],
  ])("refuses a line with %s %j", (field, value) => {
    const values = valid();
    values.lines[0] = { ...values.lines[0]!, [field]: value };
    expect(purchaseOrderFormSchema.safeParse(values).success).toBe(false);
  });

  it("a free item (cost 0) is allowed", () => {
    const values = valid();
    values.lines[0] = { ...values.lines[0]!, unitCost: "0" };
    expect(purchaseOrderFormSchema.safeParse(values).success).toBe(true);
  });

  it("the line amount and the total are exact, and ignore a line that is not a number yet", () => {
    expect(purchaseOrderLineAmount({ quantity: "3", unitCost: "0.1" })).toBe("0.3000");
    expect(purchaseOrderLineAmount({ quantity: "", unitCost: "5" })).toBeNull();
    expect(
      purchaseOrderFormTotal([
        { productId: "a", uomId: "", quantity: "3", unitCost: "0.1" },
        { productId: "b", uomId: "", quantity: "x", unitCost: "9" },
        { productId: "c", uomId: "", quantity: "2", unitCost: "10" },
      ]),
    ).toBe("20.3000");
  });

  it("the request uses each product's unit, full scale, and the instant in the organization's zone", () => {
    const request = toCreatePurchaseOrderRequest(valid(), "org-1", "Asia/Dhaka", (id) => `uom-of-${id}`);
    expect(request.occurredAt).toBe("2026-10-10T07:36:00.000Z");
    expect(request.lines).toEqual([
      {
        productId: "p-1",
        uomId: "uom-of-p-1",
        quantity: "10.000000",
        unitCost: "50.5000",
        taxCodeId: undefined,
      },
    ]);
    expect(request.memo).toBeUndefined();
  });
});

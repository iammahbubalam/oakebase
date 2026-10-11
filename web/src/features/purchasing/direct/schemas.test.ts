import { describe, expect, it } from "vitest";
import {
  directPurchaseFormDefaults,
  directPurchaseFormSchema,
  directPurchaseFormTotal,
  directPurchaseLineAmount,
  toRecordDirectPurchaseRequest,
  type DirectPurchaseFormValues,
} from "./schemas";

const valid = (): DirectPurchaseFormValues => ({
  ...directPurchaseFormDefaults({ branchId: "b-1", warehouseId: "w-1", supplierId: "s-1" }, "Asia/Dhaka"),
  occurredAt: "2026-10-10T13:36",
  lines: [
    {
      productId: "p-1",
      uomId: "",
      quantity: "10",
      unitCost: "2.5",
      batchNo: "",
      manufacturedOn: "",
      expiresOn: "",
    },
  ],
});
const issue = (values: DirectPurchaseFormValues, path: string) =>
  directPurchaseFormSchema.safeParse(values).error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("direct purchase form", () => {
  it("a complete form is valid", () => {
    expect(directPurchaseFormSchema.safeParse(valid()).success).toBe(true);
  });

  it("needs at least one product (the old form let an empty purchase through)", () => {
    expect(issue({ ...valid(), lines: [] }, "lines")).toBe("Add at least one product.");
  });

  it("a quantity must be above 0 with at most 6 decimals; a cost may be 0 but has at most 4 decimals", () => {
    const withLine = (over: object) => ({ ...valid(), lines: [{ ...valid().lines[0]!, ...over }] });
    expect(issue(withLine({ quantity: "0" }), "lines.0.quantity")).toMatch(/above 0/);
    expect(issue(withLine({ quantity: "1.1234567" }), "lines.0.quantity")).toMatch(/above 0/);
    expect(issue(withLine({ unitCost: "0" }), "lines.0.unitCost")).toBeUndefined();
    expect(issue(withLine({ unitCost: "1.12345" }), "lines.0.unitCost")).toMatch(/cost per unit/);
    expect(issue(withLine({ unitCost: "-1" }), "lines.0.unitCost")).toMatch(/cost per unit/);
    expect(issue(withLine({ manufacturedOn: "10/10/2026" }), "lines.0.manufacturedOn")).toBe("Enter a date.");
  });

  it("line amounts and the total are exact", () => {
    expect(directPurchaseLineAmount({ quantity: "3", unitCost: "0.1" })).toBe("0.3000");
    expect(directPurchaseLineAmount({ quantity: "", unitCost: "9" })).toBeNull();
    expect(
      directPurchaseFormTotal([
        { ...valid().lines[0]!, quantity: "3", unitCost: "0.1" },
        { ...valid().lines[0]!, quantity: "", unitCost: "99" },
        { ...valid().lines[0]!, quantity: "2", unitCost: "10" },
      ]),
    ).toBe("20.3000");
  });

  it("the request carries the zone's instant, each product's unit, scales, and batch details only for tracked products", () => {
    const values = valid();
    values.lines = [
      {
        productId: "p-1",
        uomId: "",
        quantity: "10",
        unitCost: "2.5",
        batchNo: " L1 ",
        manufacturedOn: "2026-10-01",
        expiresOn: "",
      },
      {
        productId: "p-2",
        uomId: "",
        quantity: "1.5",
        unitCost: "4",
        batchNo: "STRAY",
        manufacturedOn: "",
        expiresOn: "2027-01-01",
      },
    ];
    const request = toRecordDirectPurchaseRequest(values, "org-1", "Asia/Dhaka", {
      uomOf: (id) => (id === "p-1" ? "u-l" : "u-kg"),
      isBatchTracked: (id) => id === "p-1",
    });
    expect(request.occurredAt).toBe("2026-10-10T07:36:00.000Z");
    expect(request.lines).toEqual([
      {
        productId: "p-1",
        uomId: "u-l",
        quantity: "10.000000",
        unitCost: "2.5000",
        batchNo: "L1",
        manufacturedOn: "2026-10-01",
        expiresOn: undefined,
      },
      {
        productId: "p-2",
        uomId: "u-kg",
        quantity: "1.500000",
        unitCost: "4.0000",
        batchNo: undefined,
        manufacturedOn: undefined,
        expiresOn: undefined,
      },
    ]);
  });
});

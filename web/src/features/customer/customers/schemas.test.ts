import { describe, expect, it } from "vitest";
import { customerFormDefaults, customerFormSchema, toCustomerRequest } from "./schemas";

const valid = { ...customerFormDefaults(), code: "shop-1", name: "Rahim Store" };
const firstErrors = (v: typeof valid) => {
  const out: Record<string, string> = {};
  for (const i of customerFormSchema.safeParse(v).error?.issues ?? []) out[i.path.join(".")] ??= i.message;
  return out;
};

describe("customer form", () => {
  it("needs only a code and a name", () => {
    expect(customerFormSchema.safeParse(valid).success).toBe(true);
  });

  it("checks phone, credit limit and payment terms like the backend", () => {
    expect(firstErrors({ ...valid, phone: "123" }).phone).toBeDefined();
    expect(firstErrors({ ...valid, phone: "01711-000 000" })).toEqual({});
    expect(firstErrors({ ...valid, creditLimit: "-5" }).creditLimit).toBeDefined();
    expect(firstErrors({ ...valid, creditLimit: "50000.5" })).toEqual({});
    expect(firstErrors({ ...valid, paymentTermsDays: "1.5" }).paymentTermsDays).toBeDefined();
  });

  it("sends every editable field, the phone normalised, the salesperson kept", () => {
    const body = toCustomerRequest(
      { ...valid, phone: "01711-000 000", paymentTermsDays: "15" },
      { assignedTo: "u9" },
    );
    expect(Object.keys(body).sort()).toEqual(
      [
        "assignedTo",
        "bin",
        "category",
        "creditLimit",
        "externalReference",
        "legalName",
        "name",
        "notes",
        "paymentTermsDays",
        "phone",
        "priceCategory",
        "source",
      ].sort(),
    );
    expect(body).toMatchObject({
      phone: "01711000000",
      paymentTermsDays: 15,
      assignedTo: "u9",
      priceCategory: undefined,
    });
  });
});

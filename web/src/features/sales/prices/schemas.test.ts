import { describe, expect, it } from "vitest";
import {
  customerPriceFormDefaults,
  customerPriceFormSchema,
  toSetCustomerPriceRequest,
  type CustomerPriceFormValues,
} from "./schemas";

const valid = (): CustomerPriceFormValues => ({
  ...customerPriceFormDefaults("Asia/Dhaka"),
  productId: "p-1",
  unitPrice: "68.5",
  effectiveFrom: "2026-10-10T13:36",
});
const issue = (values: CustomerPriceFormValues, path: string) =>
  customerPriceFormSchema.safeParse(values).error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("customer price form", () => {
  it("a complete form is valid", () => {
    expect(customerPriceFormSchema.safeParse(valid()).success).toBe(true);
  });

  it("needs a product and a price above 0 with at most 4 decimals", () => {
    expect(issue({ ...valid(), productId: "" }, "productId")).toBe("Choose a product.");
    for (const bad of ["", "0", "-1", "abc", "1.23456"]) {
      expect(issue({ ...valid(), unitPrice: bad }, "unitPrice"), bad).toMatch(/above 0/);
    }
  });

  it("the request has the product's unit, the price at full scale and the start as the zone's instant", () => {
    expect(toSetCustomerPriceRequest(valid(), "c-1", "org-1", "Asia/Dhaka", () => "u-l")).toEqual({
      organizationId: "org-1",
      customerId: "c-1",
      productId: "p-1",
      uomId: "u-l",
      unitPrice: "68.5000",
      effectiveFrom: "2026-10-10T07:36:00.000Z",
    });
  });
});

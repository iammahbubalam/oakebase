import { describe, expect, it } from "vitest";
import { toCustomerDetail, toCustomerRow, type CustomerView } from "./mappers";

const view: CustomerView = {
  id: "c1",
  organizationId: "o1",
  code: "SHOP-12",
  name: "Rahim Store",
  legalName: null,
  bin: null,
  stage: "PROSPECT",
  convertedAt: null,
  source: "WALK_IN",
  externalReference: null,
  category: "Grocery",
  phone: "01711000000",
  priceCategory: "RETAIL",
  assignedTo: "u9",
  creditLimit: "50000.0000",
  paymentTermsDays: 15,
  notes: null,
  status: "ACTIVE",
  version: 4,
};

describe("customer mappers", () => {
  it("the list row keeps what the table shows", () => {
    expect(toCustomerRow(view)).toEqual({
      id: "c1",
      code: "SHOP-12",
      name: "Rahim Store",
      phone: "01711000000",
      stage: "PROSPECT",
      priceCategory: "RETAIL",
      status: "ACTIVE",
    });
  });

  it("the detail keeps the version and the salesperson for the edit", () => {
    expect(toCustomerDetail(view)).toMatchObject({ version: 4, assignedTo: "u9", creditLimit: "50000.0000" });
  });
});

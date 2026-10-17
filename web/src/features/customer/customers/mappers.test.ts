import { describe, expect, it } from "vitest";
import {
  ADDRESS_TYPE_LABELS,
  INTERACTION_TYPE_LABELS,
  formatCustomerAddress,
  toCustomerAddressRow,
  toCustomerContactRow,
  toCustomerDetail,
  toCustomerInteractionRow,
  toCustomerRow,
  type CustomerAddressView,
  type CustomerContactView,
  type CustomerInteractionView,
  type CustomerView,
} from "./mappers";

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

const addressView: CustomerAddressView = {
  id: "a1",
  customerId: "c1",
  addressType: "BILLING",
  address: {
    line1: "12 Mirpur Road",
    line2: "Flat 4B",
    city: "Dhaka",
    district: "Dhaka",
    postalCode: "1205",
    country: "BD",
  },
  isDefault: true,
  point: null,
  version: 2,
};

const contactView: CustomerContactView = {
  id: "ct1",
  customerId: "c1",
  name: "Rahim Uddin",
  designation: "Owner",
  phone: "01711000000",
  email: "rahim@example.com",
  primary: true,
  version: 1,
};

const interactionView: CustomerInteractionView = {
  id: "i1",
  customerId: "c1",
  interactionType: "CALL",
  occurredAt: "2026-10-05T10:00:00Z",
  notes: "Discussed order requirements",
  version: 1,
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

  it("formats customer address cleanly", () => {
    expect(
      formatCustomerAddress({
        line1: "12 Mirpur Road",
        line2: " ",
        city: "Dhaka",
        district: null,
        postalCode: "1205",
      }),
    ).toBe("12 Mirpur Road, Dhaka, 1205");
    expect(formatCustomerAddress({})).toBeNull();
    expect(formatCustomerAddress(null)).toBeNull();
    expect(formatCustomerAddress(undefined)).toBeNull();
  });

  it("maps customer address row", () => {
    expect(toCustomerAddressRow(addressView)).toEqual({
      id: "a1",
      customerId: "c1",
      addressType: "BILLING",
      address: addressView.address,
      formatted: "12 Mirpur Road, Flat 4B, Dhaka, Dhaka, 1205",
      isDefault: true,
      point: null,
      version: 2,
    });
  });

  it("maps customer contact row", () => {
    expect(toCustomerContactRow(contactView)).toEqual({
      id: "ct1",
      customerId: "c1",
      name: "Rahim Uddin",
      designation: "Owner",
      phone: "01711000000",
      email: "rahim@example.com",
      primary: true,
      version: 1,
    });
  });

  it("has labels for all address types", () => {
    expect(ADDRESS_TYPE_LABELS).toEqual({
      BILLING: "Billing",
      SHIPPING: "Shipping",
      REGISTERED: "Registered",
      OTHER: "Other",
    });
  });

  it("maps customer interaction row", () => {
    expect(toCustomerInteractionRow(interactionView)).toEqual({
      id: "i1",
      customerId: "c1",
      interactionType: "CALL",
      occurredAt: "2026-10-05T10:00:00Z",
      notes: "Discussed order requirements",
      version: 1,
    });
  });

  it("has labels for all interaction types", () => {
    expect(INTERACTION_TYPE_LABELS).toEqual({
      VISIT: "Visit",
      CALL: "Call",
      EMAIL: "Email",
      MEETING: "Meeting",
      OTHER: "Other",
    });
  });
});

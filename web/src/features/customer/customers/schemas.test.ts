import { describe, expect, it } from "vitest";
import {
  CUSTOMER_ADDRESS_FORM_FIELDS,
  CUSTOMER_CONTACT_FORM_FIELDS,
  CUSTOMER_INTERACTION_FORM_FIELDS,
  customerAddressFormDefaults,
  customerAddressFormSchema,
  customerContactFormDefaults,
  customerContactFormSchema,
  customerFormDefaults,
  customerFormSchema,
  customerInteractionFormDefaults,
  customerInteractionFormSchema,
  toCustomerAddressRequest,
  toCustomerContactRequest,
  toCustomerInteractionRequest,
  toCustomerRequest,
} from "./schemas";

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

describe("customer address form", () => {
  it("validates address form and sets defaults", () => {
    const defaults = customerAddressFormDefaults();
    expect(defaults).toEqual({
      addressType: "BILLING",
      line1: "",
      line2: "",
      city: "",
      district: "",
      postalCode: "",
      isDefault: false,
      point: { latitude: "", longitude: "", source: "", accuracyMeters: "" },
    });
    expect(customerAddressFormSchema.safeParse(defaults).success).toBe(true);
  });

  it("populates defaults from existing address row", () => {
    const populated = customerAddressFormDefaults({
      id: "a1",
      customerId: "c1",
      addressType: "SHIPPING",
      address: {
        line1: "12 Mirpur Road",
        line2: "Apt 3",
        city: "Dhaka",
        district: "Dhaka",
        postalCode: "1205",
      },
      formatted: "12 Mirpur Road, Apt 3, Dhaka, Dhaka, 1205",
      isDefault: true,
      point: null,
      version: 1,
    });
    expect(populated).toEqual({
      addressType: "SHIPPING",
      line1: "12 Mirpur Road",
      line2: "Apt 3",
      city: "Dhaka",
      district: "Dhaka",
      postalCode: "1205",
      isDefault: true,
      point: { latitude: "", longitude: "", source: "", accuracyMeters: "" },
    });
  });

  it("builds address request with all required fields", () => {
    const request = toCustomerAddressRequest({
      addressType: "SHIPPING",
      line1: "12 Mirpur Road",
      line2: "",
      city: "Dhaka",
      district: "Dhaka",
      postalCode: "1205",
      isDefault: true,
      point: { latitude: "", longitude: "", source: "", accuracyMeters: "" },
    });
    expect(request).toEqual({
      addressType: "SHIPPING",
      address: {
        line1: "12 Mirpur Road",
        line2: undefined,
        city: "Dhaka",
        district: "Dhaka",
        postalCode: "1205",
      },
      isDefault: true,
    });
    expect(CUSTOMER_ADDRESS_FORM_FIELDS).toContain("addressType");
  });
});

describe("customer contact form", () => {
  it("requires a name", () => {
    const defaults = customerContactFormDefaults();
    expect(defaults).toEqual({
      name: "",
      designation: "",
      phone: "",
      email: "",
      primary: false,
    });
    expect(customerContactFormSchema.safeParse(defaults).success).toBe(false);

    const validContact = { ...defaults, name: "Rahim Uddin" };
    expect(customerContactFormSchema.safeParse(validContact).success).toBe(true);
  });

  it("validates phone and email format", () => {
    const valid = { ...customerContactFormDefaults(), name: "Rahim Uddin" };
    expect(customerContactFormSchema.safeParse({ ...valid, phone: "123" }).success).toBe(false);
    expect(customerContactFormSchema.safeParse({ ...valid, phone: "01711-000000" }).success).toBe(true);
    expect(customerContactFormSchema.safeParse({ ...valid, email: "invalid-email" }).success).toBe(false);
    expect(customerContactFormSchema.safeParse({ ...valid, email: "rahim@example.com" }).success).toBe(true);
  });

  it("populates defaults from existing contact row", () => {
    const populated = customerContactFormDefaults({
      id: "ct1",
      customerId: "c1",
      name: "Rahim Uddin",
      designation: "Manager",
      phone: "01711000000",
      email: "rahim@example.com",
      primary: true,
      version: 2,
    });
    expect(populated).toEqual({
      name: "Rahim Uddin",
      designation: "Manager",
      phone: "01711000000",
      email: "rahim@example.com",
      primary: true,
    });
  });

  it("builds contact request with all required fields", () => {
    const request = toCustomerContactRequest({
      name: "  Rahim Uddin  ",
      designation: "Manager",
      phone: "01711-000 000",
      email: "",
      primary: true,
    });
    expect(request).toEqual({
      name: "Rahim Uddin",
      designation: "Manager",
      phone: "01711000000",
      email: undefined,
      primary: true,
    });
    expect(CUSTOMER_CONTACT_FORM_FIELDS).toContain("name");
  });
});

describe("customer interaction form", () => {
  it("validates interaction form and sets defaults", () => {
    const defaults = customerInteractionFormDefaults("UTC", {
      id: "i1",
      customerId: "c1",
      interactionType: "MEETING",
      occurredAt: "2026-10-05T10:00:00.000Z",
      notes: "Met with client",
      version: 1,
    });
    expect(defaults).toEqual({
      interactionType: "MEETING",
      occurredAt: "2026-10-05T10:00",
      notes: "Met with client",
    });
    expect(customerInteractionFormSchema.safeParse(defaults).success).toBe(true);
  });

  it("sets fallback defaults when no interaction is provided", () => {
    const defaults = customerInteractionFormDefaults("Asia/Dhaka");
    expect(defaults.interactionType).toBe("CALL");
    expect(defaults.notes).toBe("");
    expect(defaults.occurredAt).toBeDefined();
    expect(customerInteractionFormSchema.safeParse(defaults).success).toBe(true);
  });

  it("requires date and time and validates interaction type", () => {
    expect(
      customerInteractionFormSchema.safeParse({
        interactionType: "CALL",
        occurredAt: "",
        notes: "",
      }).success,
    ).toBe(false);

    expect(
      customerInteractionFormSchema.safeParse({
        interactionType: "INVALID",
        occurredAt: "2026-10-05T10:00",
        notes: "",
      }).success,
    ).toBe(false);
  });

  it("builds interaction request with all required fields", () => {
    const request = toCustomerInteractionRequest(
      {
        interactionType: "EMAIL",
        occurredAt: "2026-09-28T00:30",
        notes: "Follow-up email",
      },
      "Asia/Dhaka",
    );
    expect(request).toEqual({
      interactionType: "EMAIL",
      occurredAt: "2026-09-27T18:30:00.000Z",
      notes: "Follow-up email",
    });
    expect(CUSTOMER_INTERACTION_FORM_FIELDS).toContain("interactionType");
    expect(CUSTOMER_INTERACTION_FORM_FIELDS).toContain("occurredAt");
    expect(CUSTOMER_INTERACTION_FORM_FIELDS).toContain("notes");
  });
});

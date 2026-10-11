import { describe, expect, it } from "vitest";
import {
  SUPPLIER_ADDRESS_ERROR_FIELDS,
  SUPPLIER_ADDRESS_FORM_FIELDS,
  SUPPLIER_CONTACT_ERROR_FIELDS,
  SUPPLIER_CONTACT_FORM_FIELDS,
  SUPPLIER_ERROR_FIELDS,
  SUPPLIER_FILTERS,
  SUPPLIER_FORM_FIELDS,
  supplierAddressFormDefaults,
  supplierAddressFormSchema,
  supplierContactFormDefaults,
  supplierContactFormSchema,
  supplierFormDefaults,
  supplierFormSchema,
  toSupplierAddressRequest,
  toSupplierContactRequest,
  toSupplierCreateRequest,
  toSupplierUpdateRequest,
} from "./schemas";

const valid = { ...supplierFormDefaults(), code: "SUP-1", name: "Acme Supplies Ltd" };
const firstErrors = (v: typeof valid) => {
  const out: Record<string, string> = {};
  for (const i of supplierFormSchema.safeParse(v).error?.issues ?? []) out[i.path.join(".")] ??= i.message;
  return out;
};

describe("supplier form", () => {
  it("needs only a code and a name with default kind", () => {
    expect(supplierFormSchema.safeParse(valid).success).toBe(true);
  });

  it("checks payment terms and lead time days", () => {
    expect(firstErrors({ ...valid, paymentTermsDays: "abc" }).paymentTermsDays).toBeDefined();
    expect(firstErrors({ ...valid, paymentTermsDays: "30" })).toEqual({});
    expect(firstErrors({ ...valid, leadTimeDays: "-5" }).leadTimeDays).toBeDefined();
    expect(firstErrors({ ...valid, leadTimeDays: "7" })).toEqual({});
  });

  it("validates payment methods and mobile providers", () => {
    expect(firstErrors({ ...valid, preferredPaymentMethod: "INVALID" }).preferredPaymentMethod).toBeDefined();
    expect(firstErrors({ ...valid, preferredPaymentMethod: "BANK_TRANSFER" })).toEqual({});
    expect(firstErrors({ ...valid, mobileBankingProvider: "INVALID" }).mobileBankingProvider).toBeDefined();
    expect(firstErrors({ ...valid, mobileBankingProvider: "BKASH" })).toEqual({});
  });

  it("creates create request with all fields", () => {
    const body = toSupplierCreateRequest(
      {
        ...valid,
        paymentTermsDays: "30",
        leadTimeDays: "7",
        preferredPaymentMethod: "BANK_TRANSFER",
        mobileBankingProvider: "BKASH",
      },
      "org-1",
    );
    expect(body).toEqual({
      organizationId: "org-1",
      code: "SUP-1",
      name: "Acme Supplies Ltd",
      legalName: undefined,
      supplierKind: "COMPANY",
      nationalId: undefined,
      bin: undefined,
      tin: undefined,
      tradeLicenseNo: undefined,
      category: undefined,
      paymentTermsDays: 30,
      leadTimeDays: 7,
      preferred: false,
      preferredPaymentMethod: "BANK_TRANSFER",
      bankName: undefined,
      bankBranch: undefined,
      bankAccountNumber: undefined,
      bankRoutingNumber: undefined,
      mobileBankingProvider: "BKASH",
      mobileBankingNumber: undefined,
      website: undefined,
      notes: undefined,
    });
  });

  it("creates update request with all fields", () => {
    const body = toSupplierUpdateRequest({
      ...valid,
      name: "  Acme Corp  ",
      legalName: "Acme Corporation",
      paymentTermsDays: "15",
      leadTimeDays: "",
      preferred: true,
    });
    expect(body).toEqual({
      name: "Acme Corp",
      legalName: "Acme Corporation",
      supplierKind: "COMPANY",
      nationalId: undefined,
      bin: undefined,
      tin: undefined,
      tradeLicenseNo: undefined,
      category: undefined,
      paymentTermsDays: 15,
      leadTimeDays: undefined,
      preferred: true,
      preferredPaymentMethod: undefined,
      bankName: undefined,
      bankBranch: undefined,
      bankAccountNumber: undefined,
      bankRoutingNumber: undefined,
      mobileBankingProvider: undefined,
      mobileBankingNumber: undefined,
      website: undefined,
      notes: undefined,
    });
  });

  it("has supplier form fields and error fields configured", () => {
    expect(SUPPLIER_FORM_FIELDS).toContain("code");
    expect(SUPPLIER_FORM_FIELDS).toContain("name");
    expect(SUPPLIER_ERROR_FIELDS["SUPPLIER.CODE_TAKEN"]).toBeDefined();
    expect(SUPPLIER_ERROR_FIELDS["SUPPLIER.BIN_TAKEN"]).toBeDefined();
  });
});

describe("supplier address form", () => {
  it("validates address form and sets defaults", () => {
    const defaults = supplierAddressFormDefaults();
    expect(defaults).toEqual({
      addressType: "BILLING",
      line1: "",
      line2: "",
      city: "",
      district: "",
      postalCode: "",
      isDefault: false,
    });
    expect(supplierAddressFormSchema.safeParse(defaults).success).toBe(true);
  });

  it("populates defaults from existing address row", () => {
    const populated = supplierAddressFormDefaults({
      id: "a1",
      supplierId: "s1",
      addressType: "SHIPPING",
      address: {
        line1: "45 Station Road",
        line2: "Level 2",
        city: "Dhaka",
        district: "Dhaka",
        postalCode: "1000",
      },
      formatted: "45 Station Road, Level 2, Dhaka, Dhaka, 1000",
      isDefault: true,
      version: 1,
    });
    expect(populated).toEqual({
      addressType: "SHIPPING",
      line1: "45 Station Road",
      line2: "Level 2",
      city: "Dhaka",
      district: "Dhaka",
      postalCode: "1000",
      isDefault: true,
    });
  });

  it("builds address request with all required fields", () => {
    const request = toSupplierAddressRequest({
      addressType: "SHIPPING",
      line1: "45 Station Road",
      line2: "",
      city: "Dhaka",
      district: "Dhaka",
      postalCode: "1000",
      isDefault: true,
    });
    expect(request).toEqual({
      addressType: "SHIPPING",
      address: {
        line1: "45 Station Road",
        line2: undefined,
        city: "Dhaka",
        district: "Dhaka",
        postalCode: "1000",
      },
      isDefault: true,
    });
    expect(SUPPLIER_ADDRESS_FORM_FIELDS).toContain("addressType");
    expect(SUPPLIER_ADDRESS_ERROR_FIELDS).toEqual({});
  });
});

describe("supplier contact form", () => {
  it("requires a name", () => {
    const defaults = supplierContactFormDefaults();
    expect(defaults).toEqual({
      name: "",
      designation: "",
      phone: "",
      email: "",
      primary: false,
    });
    expect(supplierContactFormSchema.safeParse(defaults).success).toBe(false);

    const validContact = { ...defaults, name: "Karim Khan" };
    expect(supplierContactFormSchema.safeParse(validContact).success).toBe(true);
  });

  it("validates phone and email format", () => {
    const contact = { ...supplierContactFormDefaults(), name: "Karim Khan" };
    expect(supplierContactFormSchema.safeParse({ ...contact, phone: "123" }).success).toBe(false);
    expect(supplierContactFormSchema.safeParse({ ...contact, phone: "01711-000000" }).success).toBe(true);
    expect(supplierContactFormSchema.safeParse({ ...contact, email: "not-an-email" }).success).toBe(false);
    expect(supplierContactFormSchema.safeParse({ ...contact, email: "karim@example.com" }).success).toBe(
      true,
    );
  });

  it("populates defaults from existing contact row", () => {
    const populated = supplierContactFormDefaults({
      id: "c1",
      supplierId: "s1",
      name: "Karim Khan",
      designation: "Sales Rep",
      phone: "01711000000",
      email: "karim@example.com",
      primary: true,
      version: 2,
    });
    expect(populated).toEqual({
      name: "Karim Khan",
      designation: "Sales Rep",
      phone: "01711000000",
      email: "karim@example.com",
      primary: true,
    });
  });

  it("builds contact request with all required fields", () => {
    const request = toSupplierContactRequest({
      name: "  Karim Khan  ",
      designation: "Sales Rep",
      phone: "01711-000 000",
      email: "",
      primary: true,
    });
    expect(request).toEqual({
      name: "Karim Khan",
      designation: "Sales Rep",
      phone: "01711000000",
      email: undefined,
      primary: true,
    });
    expect(SUPPLIER_CONTACT_FORM_FIELDS).toContain("name");
    expect(SUPPLIER_CONTACT_ERROR_FIELDS["SUPPLIER.PHONE_INVALID"]).toBeDefined();
  });
});

describe("supplier filters", () => {
  it("allows optional search query", () => {
    expect(SUPPLIER_FILTERS.q.safeParse("Acme").success).toBe(true);
    expect(SUPPLIER_FILTERS.q.safeParse(undefined).success).toBe(true);
  });
});

describe("supplier website", () => {
  const base = { code: "ACME", name: "Acme", supplierKind: "COMPANY" };
  const issues = (website: string) => {
    const r = supplierFormSchema.safeParse({ ...supplierFormDefaults(), ...base, website });
    return r.success ? [] : r.error.issues.map((i) => String(i.path[0]));
  };
  it("must be a web address with a scheme: 'acme.com.bd' would become a relative link, 'javascript:' no link at all", () => {
    expect(issues("https://acme.com.bd")).not.toContain("website");
    expect(issues("")).not.toContain("website");
    for (const bad of ["acme.com.bd", "javascript:alert(1)", "ftp://x.y", "http://"]) {
      expect(issues(bad)).toContain("website");
    }
  });
});

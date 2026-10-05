import { describe, expect, it } from "vitest";
import {
  ADDRESS_TYPE_LABELS,
  MOBILE_BANKING_PROVIDER_LABELS,
  PAYMENT_METHOD_LABELS,
  SUPPLIER_KIND_LABELS,
  formatSupplierAddress,
  toSupplierAddressRow,
  toSupplierContactRow,
  toSupplierDetail,
  toSupplierRow,
  type SupplierAddressView,
  type SupplierContactView,
  type SupplierView,
} from "./mappers";

const view: SupplierView = {
  id: "s1",
  organizationId: "o1",
  code: "SUP-01",
  name: "Acme Supplies Ltd",
  legalName: "Acme Supplies Limited",
  supplierKind: "COMPANY",
  nationalId: null,
  bin: "123456789",
  tin: "987654321",
  tradeLicenseNo: "TL-001",
  category: "Hardware",
  paymentTermsDays: 30,
  leadTimeDays: 7,
  preferred: true,
  preferredPaymentMethod: "BANK_TRANSFER",
  bankName: "Sonali Bank",
  bankBranch: "Motijheel",
  bankAccountNumber: "123456",
  bankRoutingNumber: "098765",
  mobileBankingProvider: "BKASH",
  mobileBankingNumber: "01711000000",
  website: "https://acme.example.com",
  notes: "Reliable supplier",
  status: "ACTIVE",
  version: 3,
};

const addressView: SupplierAddressView = {
  id: "a1",
  supplierId: "s1",
  addressType: "BILLING",
  address: {
    line1: "45 Station Road",
    line2: "Level 2",
    city: "Dhaka",
    district: "Dhaka",
    postalCode: "1000",
    country: "BD",
  },
  isDefault: true,
  version: 2,
};

const contactView: SupplierContactView = {
  id: "c1",
  supplierId: "s1",
  name: "Karim Khan",
  designation: "Sales Rep",
  phone: "01711000000",
  email: "karim@example.com",
  primary: true,
  version: 1,
};

describe("supplier mappers", () => {
  it("the list row keeps what the table shows", () => {
    expect(toSupplierRow(view)).toEqual({
      id: "s1",
      code: "SUP-01",
      name: "Acme Supplies Ltd",
      supplierKind: "COMPANY",
      category: "Hardware",
      paymentTermsDays: 30,
      preferred: true,
      status: "ACTIVE",
    });
  });

  it("the detail keeps all fields and the version for edit", () => {
    expect(toSupplierDetail(view)).toEqual({
      id: "s1",
      code: "SUP-01",
      name: "Acme Supplies Ltd",
      legalName: "Acme Supplies Limited",
      supplierKind: "COMPANY",
      nationalId: null,
      bin: "123456789",
      tin: "987654321",
      tradeLicenseNo: "TL-001",
      category: "Hardware",
      paymentTermsDays: 30,
      leadTimeDays: 7,
      preferred: true,
      preferredPaymentMethod: "BANK_TRANSFER",
      bankName: "Sonali Bank",
      bankBranch: "Motijheel",
      bankAccountNumber: "123456",
      bankRoutingNumber: "098765",
      mobileBankingProvider: "BKASH",
      mobileBankingNumber: "01711000000",
      website: "https://acme.example.com",
      notes: "Reliable supplier",
      status: "ACTIVE",
      version: 3,
    });
  });

  it("formats supplier address cleanly", () => {
    expect(
      formatSupplierAddress({
        line1: "45 Station Road",
        line2: " ",
        city: "Dhaka",
        district: null,
        postalCode: "1000",
      }),
    ).toBe("45 Station Road, Dhaka, 1000");
    expect(formatSupplierAddress({})).toBeNull();
    expect(formatSupplierAddress(null)).toBeNull();
    expect(formatSupplierAddress(undefined)).toBeNull();
  });

  it("maps supplier address row", () => {
    expect(toSupplierAddressRow(addressView)).toEqual({
      id: "a1",
      supplierId: "s1",
      addressType: "BILLING",
      address: addressView.address,
      formatted: "45 Station Road, Level 2, Dhaka, Dhaka, 1000",
      isDefault: true,
      version: 2,
    });
  });

  it("maps supplier contact row", () => {
    expect(toSupplierContactRow(contactView)).toEqual({
      id: "c1",
      supplierId: "s1",
      name: "Karim Khan",
      designation: "Sales Rep",
      phone: "01711000000",
      email: "karim@example.com",
      primary: true,
      version: 1,
    });
  });

  it("has labels for supplier kind, payment methods, mobile providers, and address types", () => {
    expect(SUPPLIER_KIND_LABELS).toEqual({
      INDIVIDUAL: "Individual",
      COMPANY: "Company",
    });
    expect(PAYMENT_METHOD_LABELS).toEqual({
      CASH: "Cash",
      BANK_TRANSFER: "Bank transfer",
      MOBILE_BANKING: "Mobile banking",
      CHEQUE: "Cheque",
    });
    expect(MOBILE_BANKING_PROVIDER_LABELS).toEqual({
      BKASH: "bKash",
      NAGAD: "Nagad",
      ROCKET: "Rocket",
      OTHER: "Other",
    });
    expect(ADDRESS_TYPE_LABELS).toEqual({
      BILLING: "Billing",
      SHIPPING: "Shipping",
      REGISTERED: "Registered",
      OTHER: "Other",
    });
  });
});

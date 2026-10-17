import type { PickerOption } from "@/components/patterns/option-picker.client";
import type { LifecycleStatus } from "@/domain/lifecycle-status";
import type { components } from "@/generated/schema";

export type SupplierView = components["schemas"]["SupplierView"];
export type SupplierAddressView = components["schemas"]["SupplierAddressView"];
export type SupplierContactView = components["schemas"]["SupplierContactView"];

export type SupplierKind = components["schemas"]["SupplierView"]["supplierKind"];
export type PreferredPaymentMethod = NonNullable<
  components["schemas"]["SupplierView"]["preferredPaymentMethod"]
>;
export type MobileBankingProvider = NonNullable<
  components["schemas"]["SupplierView"]["mobileBankingProvider"]
>;
export type AddressType = components["schemas"]["SupplierAddressView"]["addressType"];

export const SUPPLIER_KIND_LABELS: Record<SupplierKind, string> = {
  INDIVIDUAL: "Individual",
  COMPANY: "Company",
};

export const PAYMENT_METHOD_LABELS: Record<PreferredPaymentMethod, string> = {
  CASH: "Cash",
  BANK_TRANSFER: "Bank transfer",
  MOBILE_BANKING: "Mobile banking",
  CHEQUE: "Cheque",
};

export const MOBILE_BANKING_PROVIDER_LABELS: Record<MobileBankingProvider, string> = {
  BKASH: "bKash",
  NAGAD: "Nagad",
  ROCKET: "Rocket",
  OTHER: "Other",
};

export const ADDRESS_TYPE_LABELS: Record<AddressType, string> = {
  BILLING: "Billing",
  SHIPPING: "Shipping",
  REGISTERED: "Registered",
  OTHER: "Other",
};

export type SupplierRow = {
  id: string;
  code: string;
  name: string;
  supplierKind: SupplierKind;
  category: string | null;
  paymentTermsDays: number | null;
  preferred: boolean;
  status: LifecycleStatus;
};

export function toSupplierRow(view: SupplierView): SupplierRow {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    supplierKind: view.supplierKind,
    category: view.category,
    paymentTermsDays: view.paymentTermsDays,
    preferred: view.preferred,
    status: view.status,
  };
}

export type SupplierDetail = {
  id: string;
  code: string;
  name: string;
  legalName: string | null;
  supplierKind: SupplierKind;
  nationalId: string | null;
  bin: string | null;
  tin: string | null;
  tradeLicenseNo: string | null;
  category: string | null;
  paymentTermsDays: number | null;
  leadTimeDays: number | null;
  preferred: boolean;
  preferredPaymentMethod: PreferredPaymentMethod | null;
  bankName: string | null;
  bankBranch: string | null;
  bankAccountNumber: string | null;
  bankRoutingNumber: string | null;
  mobileBankingProvider: MobileBankingProvider | null;
  mobileBankingNumber: string | null;
  website: string | null;
  notes: string | null;
  status: LifecycleStatus;
  version: number;
};

export function toSupplierDetail(view: SupplierView): SupplierDetail {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    legalName: view.legalName,
    supplierKind: view.supplierKind,
    nationalId: view.nationalId,
    bin: view.bin,
    tin: view.tin,
    tradeLicenseNo: view.tradeLicenseNo,
    category: view.category,
    paymentTermsDays: view.paymentTermsDays,
    leadTimeDays: view.leadTimeDays,
    preferred: view.preferred,
    preferredPaymentMethod: view.preferredPaymentMethod,
    bankName: view.bankName,
    bankBranch: view.bankBranch,
    bankAccountNumber: view.bankAccountNumber,
    bankRoutingNumber: view.bankRoutingNumber,
    mobileBankingProvider: view.mobileBankingProvider,
    mobileBankingNumber: view.mobileBankingNumber,
    website: view.website,
    notes: view.notes,
    status: view.status,
    version: view.version,
  };
}

export type SupplierAddressRow = {
  id: string;
  supplierId: string;
  addressType: AddressType;
  address: components["schemas"]["Address"];
  formatted: string | null;
  isDefault: boolean;
  version: number;
};

export type SupplierContactRow = {
  id: string;
  supplierId: string;
  name: string;
  designation: string | null;
  phone: string | null;
  email: string | null;
  primary: boolean;
  version: number;
};

export function formatSupplierAddress(
  address: components["schemas"]["Address"] | null | undefined,
): string | null {
  if (!address) return null;
  const parts = [address.line1, address.line2, address.city, address.district, address.postalCode].filter(
    (p): p is string => Boolean(p && p.trim()),
  );
  return parts.length ? parts.join(", ") : null;
}

export function toSupplierAddressRow(view: SupplierAddressView): SupplierAddressRow {
  return {
    id: view.id,
    supplierId: view.supplierId,
    addressType: view.addressType,
    address: view.address ?? {},
    formatted: formatSupplierAddress(view.address),
    isDefault: view.isDefault,
    version: view.version,
  };
}

export function toSupplierContactRow(view: SupplierContactView): SupplierContactRow {
  return {
    id: view.id,
    supplierId: view.supplierId,
    name: view.name,
    designation: view.designation,
    phone: view.phone,
    email: view.email,
    primary: view.primary,
    version: view.version,
  };
}

/** A supplier as a picker offers it: `Name (CODE)`; the code also selects it when typed whole. */
export function toSupplierOption(supplier: Pick<SupplierView, "id" | "code" | "name">): PickerOption {
  return { id: supplier.id, label: `${supplier.name} (${supplier.code})`, keys: [supplier.code] };
}

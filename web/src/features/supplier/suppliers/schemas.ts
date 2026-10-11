import * as z from "zod/mini";
import {
  codeField,
  optionalEmail,
  optionalText,
  orNone,
  requiredText,
  type EveryField,
} from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { normalizeCode } from "@/domain/code";
import type { components } from "@/generated/schema";
import type {
  AddressType,
  MobileBankingProvider,
  PreferredPaymentMethod,
  SupplierAddressRow,
  SupplierContactRow,
  SupplierDetail,
  SupplierKind,
} from "./mappers";
import { isValidPhone, normalizePhone } from "./phone";

export const SUPPLIER_FILTERS = {
  q: z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(100))),
};

export type SupplierFilters = { q?: string };

const SUPPLIER_KINDS = ["INDIVIDUAL", "COMPANY"] as const;
const PAYMENT_METHODS = ["CASH", "BANK_TRANSFER", "MOBILE_BANKING", "CHEQUE"] as const;
const MOBILE_BANKING_PROVIDERS = ["BKASH", "NAGAD", "ROCKET", "OTHER"] as const;
const ADDRESS_TYPES = ["BILLING", "SHIPPING", "REGISTERED", "OTHER"] as const;

export const supplierFormSchema = z.object({
  code: codeField(),
  name: requiredText(200, "Enter a name."),
  legalName: optionalText(200),
  supplierKind: z.enum(SUPPLIER_KINDS),
  nationalId: optionalText(50),
  bin: optionalText(20),
  tin: optionalText(50),
  tradeLicenseNo: optionalText(100),
  category: optionalText(50),
  paymentTermsDays: z
    .string()
    .check(z.refine((v) => v.trim() === "" || /^[0-9]{1,4}$/.test(v.trim()), "Whole days, 0 or more.")),
  leadTimeDays: z
    .string()
    .check(z.refine((v) => v.trim() === "" || /^[0-9]{1,4}$/.test(v.trim()), "Whole days, 0 or more.")),
  preferred: z.boolean(),
  preferredPaymentMethod: z
    .string()
    .check(
      z.refine(
        (v) => v === "" || (PAYMENT_METHODS as readonly string[]).includes(v),
        "Choose a payment method.",
      ),
    ),
  bankName: optionalText(100),
  bankBranch: optionalText(100),
  bankAccountNumber: optionalText(50),
  bankRoutingNumber: optionalText(50),
  mobileBankingProvider: z
    .string()
    .check(
      z.refine(
        (v) => v === "" || (MOBILE_BANKING_PROVIDERS as readonly string[]).includes(v),
        "Choose a provider.",
      ),
    ),
  mobileBankingNumber: optionalText(50),
  website: optionalText(200),
  notes: optionalText(2000),
});

export type SupplierFormValues = z.infer<typeof supplierFormSchema>;

export const SUPPLIER_FORM_FIELDS = [
  "code",
  "name",
  "legalName",
  "supplierKind",
  "nationalId",
  "bin",
  "tin",
  "tradeLicenseNo",
  "category",
  "paymentTermsDays",
  "leadTimeDays",
  "preferred",
  "preferredPaymentMethod",
  "bankName",
  "bankBranch",
  "bankAccountNumber",
  "bankRoutingNumber",
  "mobileBankingProvider",
  "mobileBankingNumber",
  "website",
  "notes",
] as const;

export const SUPPLIER_ERROR_FIELDS: Record<string, FieldErrorRule<SupplierFormValues>> = {
  "SUPPLIER.CODE_TAKEN": {
    field: "code",
    message: "Another supplier in this organization already uses this code.",
  },
  "SUPPLIER.BIN_TAKEN": {
    field: "bin",
    message: "Another supplier in this organization already uses this BIN.",
  },
};

type CreateSupplierRequest = components["schemas"]["CreateSupplierRequest"];
type UpdateSupplierRequest = components["schemas"]["UpdateSupplierRequest"];

export function supplierFormDefaults(supplier?: Partial<SupplierDetail> | null): SupplierFormValues {
  return {
    code: supplier?.code ?? "",
    name: supplier?.name ?? "",
    legalName: supplier?.legalName ?? "",
    supplierKind: supplier?.supplierKind ?? "COMPANY",
    nationalId: supplier?.nationalId ?? "",
    bin: supplier?.bin ?? "",
    tin: supplier?.tin ?? "",
    tradeLicenseNo: supplier?.tradeLicenseNo ?? "",
    category: supplier?.category ?? "",
    paymentTermsDays: supplier?.paymentTermsDays != null ? String(supplier.paymentTermsDays) : "",
    leadTimeDays: supplier?.leadTimeDays != null ? String(supplier.leadTimeDays) : "",
    preferred: supplier?.preferred ?? false,
    preferredPaymentMethod: supplier?.preferredPaymentMethod ?? "",
    bankName: supplier?.bankName ?? "",
    bankBranch: supplier?.bankBranch ?? "",
    bankAccountNumber: supplier?.bankAccountNumber ?? "",
    bankRoutingNumber: supplier?.bankRoutingNumber ?? "",
    mobileBankingProvider: supplier?.mobileBankingProvider ?? "",
    mobileBankingNumber: supplier?.mobileBankingNumber ?? "",
    website: supplier?.website ?? "",
    notes: supplier?.notes ?? "",
  };
}

export function toSupplierCreateRequest(
  values: SupplierFormValues,
  organizationId: string,
): EveryField<CreateSupplierRequest> {
  return {
    organizationId,
    code: normalizeCode(values.code),
    name: values.name.trim(),
    legalName: orNone(values.legalName),
    supplierKind: values.supplierKind as SupplierKind,
    nationalId: orNone(values.nationalId),
    bin: orNone(values.bin),
    tin: orNone(values.tin),
    tradeLicenseNo: orNone(values.tradeLicenseNo),
    category: orNone(values.category),
    paymentTermsDays: values.paymentTermsDays.trim() ? Number(values.paymentTermsDays) : undefined,
    leadTimeDays: values.leadTimeDays.trim() ? Number(values.leadTimeDays) : undefined,
    preferred: values.preferred,
    preferredPaymentMethod: (values.preferredPaymentMethod || undefined) as
      PreferredPaymentMethod | undefined,
    bankName: orNone(values.bankName),
    bankBranch: orNone(values.bankBranch),
    bankAccountNumber: orNone(values.bankAccountNumber),
    bankRoutingNumber: orNone(values.bankRoutingNumber),
    mobileBankingProvider: (values.mobileBankingProvider || undefined) as MobileBankingProvider | undefined,
    mobileBankingNumber: orNone(values.mobileBankingNumber),
    website: orNone(values.website),
    notes: orNone(values.notes),
  };
}

export function toSupplierUpdateRequest(values: SupplierFormValues): EveryField<UpdateSupplierRequest> {
  return {
    name: values.name.trim(),
    legalName: orNone(values.legalName),
    supplierKind: values.supplierKind as SupplierKind,
    nationalId: orNone(values.nationalId),
    bin: orNone(values.bin),
    tin: orNone(values.tin),
    tradeLicenseNo: orNone(values.tradeLicenseNo),
    category: orNone(values.category),
    paymentTermsDays: values.paymentTermsDays.trim() ? Number(values.paymentTermsDays) : undefined,
    leadTimeDays: values.leadTimeDays.trim() ? Number(values.leadTimeDays) : undefined,
    preferred: values.preferred,
    preferredPaymentMethod: (values.preferredPaymentMethod || undefined) as
      PreferredPaymentMethod | undefined,
    bankName: orNone(values.bankName),
    bankBranch: orNone(values.bankBranch),
    bankAccountNumber: orNone(values.bankAccountNumber),
    bankRoutingNumber: orNone(values.bankRoutingNumber),
    mobileBankingProvider: (values.mobileBankingProvider || undefined) as MobileBankingProvider | undefined,
    mobileBankingNumber: orNone(values.mobileBankingNumber),
    website: orNone(values.website),
    notes: orNone(values.notes),
  };
}

export const supplierAddressFormSchema = z.object({
  addressType: z.enum(ADDRESS_TYPES),
  line1: optionalText(200),
  line2: optionalText(200),
  city: optionalText(100),
  district: optionalText(100),
  postalCode: optionalText(20),
  isDefault: z.boolean(),
});

export type SupplierAddressFormValues = z.infer<typeof supplierAddressFormSchema>;

export const SUPPLIER_ADDRESS_FORM_FIELDS = [
  "addressType",
  "line1",
  "line2",
  "city",
  "district",
  "postalCode",
  "isDefault",
] as const;

export const SUPPLIER_ADDRESS_ERROR_FIELDS: Record<string, FieldErrorRule<SupplierAddressFormValues>> = {};

export function supplierAddressFormDefaults(address?: SupplierAddressRow | null): SupplierAddressFormValues {
  return {
    addressType: (address?.addressType ?? "BILLING") as AddressType,
    line1: address?.address?.line1 ?? "",
    line2: address?.address?.line2 ?? "",
    city: address?.address?.city ?? "",
    district: address?.address?.district ?? "",
    postalCode: address?.address?.postalCode ?? "",
    isDefault: address?.isDefault ?? false,
  };
}

type CreateSupplierAddressRequest = components["schemas"]["CreateSupplierAddressRequest"];
type UpdateSupplierAddressRequest = components["schemas"]["UpdateSupplierAddressRequest"];

/**
 * `defaultOrFalse` is a getter the backend published in its OpenAPI by mistake; sending it is refused as
 * "the request could not be read" (thread F-007), so it is left out.
 */
export function toSupplierAddressRequest(
  values: SupplierAddressFormValues,
): EveryField<Omit<CreateSupplierAddressRequest & UpdateSupplierAddressRequest, "defaultOrFalse">> {
  return {
    addressType: values.addressType,
    address: {
      line1: orNone(values.line1),
      line2: orNone(values.line2),
      city: orNone(values.city),
      district: orNone(values.district),
      postalCode: orNone(values.postalCode),
    },
    isDefault: values.isDefault,
  };
}

export const supplierContactFormSchema = z.object({
  name: requiredText(200, "Enter a name."),
  designation: optionalText(100),
  phone: z
    .string()
    .check(z.maxLength(50), z.refine(isValidPhone, "6 to 15 digits, e.g. 01711-000000 or +8801711000000.")),
  email: optionalEmail(200),
  primary: z.boolean(),
});

export type SupplierContactFormValues = z.infer<typeof supplierContactFormSchema>;

export const SUPPLIER_CONTACT_FORM_FIELDS = ["name", "designation", "phone", "email", "primary"] as const;

export const SUPPLIER_CONTACT_ERROR_FIELDS: Record<string, FieldErrorRule<SupplierContactFormValues>> = {
  "SUPPLIER.PHONE_INVALID": {
    field: "phone",
    message: "The phone number must be 6 to 15 digits, optionally starting with +.",
  },
};

export function supplierContactFormDefaults(contact?: SupplierContactRow | null): SupplierContactFormValues {
  return {
    name: contact?.name ?? "",
    designation: contact?.designation ?? "",
    phone: contact?.phone ?? "",
    email: contact?.email ?? "",
    primary: contact?.primary ?? false,
  };
}

type CreateSupplierContactRequest = components["schemas"]["CreateSupplierContactRequest"];
type UpdateSupplierContactRequest = components["schemas"]["UpdateSupplierContactRequest"];

export function toSupplierContactRequest(
  values: SupplierContactFormValues,
): EveryField<CreateSupplierContactRequest & UpdateSupplierContactRequest> {
  return {
    name: values.name.trim(),
    designation: orNone(values.designation),
    phone: normalizePhone(values.phone) ?? undefined,
    email: orNone(values.email),
    primary: values.primary,
  };
}

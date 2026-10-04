import * as z from "zod/mini";
import { codeField, optionalText, orNone, requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import type { components } from "@/generated/schema";
import { isValidPhone, normalizePhone } from "./phone";
import { CUSTOMER_SOURCE, CUSTOMER_STAGE, PRICE_CATEGORY, type CustomerStage } from "./stage";

const STAGES = Object.keys(CUSTOMER_STAGE) as [CustomerStage, ...CustomerStage[]];

/** The list's URL parameters (rule D4): `?q=` code prefix or name, `?stage=` one pipeline stage. */
export const CUSTOMER_FILTERS = {
  q: z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(100))),
  stage: z.optional(z.enum(STAGES)),
};

export type CustomerFilters = { q?: string; stage?: CustomerStage };

const MONEY = /^[0-9]{1,15}(\.[0-9]{1,4})?$/;

/** The customer form, mirroring `CreateCustomerRequest` / `UpdateCustomerRequest`. */
export const customerFormSchema = z.object({
  code: codeField(),
  name: requiredText(200, "Enter a name."),
  legalName: optionalText(200),
  bin: optionalText(20),
  phone: z
    .string()
    .check(z.maxLength(30), z.refine(isValidPhone, "6 to 15 digits, e.g. 01711-000000 or +8801711000000.")),
  stage: z.enum(STAGES),
  source: z.enum(
    Object.keys(CUSTOMER_SOURCE) as [keyof typeof CUSTOMER_SOURCE, ...(keyof typeof CUSTOMER_SOURCE)[]],
  ),
  category: optionalText(50),
  externalReference: optionalText(100),
  priceCategory: z.string().check(z.refine((v) => v === "" || v in PRICE_CATEGORY, "Choose a price list.")),
  creditLimit: z
    .string()
    .check(
      z.refine((v) => v.trim() === "" || MONEY.test(v.trim()), "An amount, 0 or more, up to 4 decimals."),
    ),
  paymentTermsDays: z
    .string()
    .check(z.refine((v) => v.trim() === "" || /^[0-9]{1,4}$/.test(v.trim()), "Whole days, 0 or more.")),
  notes: optionalText(2000),
});

export type CustomerFormValues = z.infer<typeof customerFormSchema>;

export const CUSTOMER_FORM_FIELDS = [
  "code",
  "name",
  "legalName",
  "bin",
  "phone",
  "stage",
  "source",
  "category",
  "externalReference",
  "priceCategory",
  "creditLimit",
  "paymentTermsDays",
  "notes",
] as const;

/** The four unique keys per organization, plus the phone rule — each lands on its own field. */
export const CUSTOMER_ERROR_FIELDS: Record<string, FieldErrorRule<CustomerFormValues>> = {
  "CUSTOMER.CODE_TAKEN": {
    field: "code",
    message: "Another customer in this organization already uses this code.",
  },
  "CUSTOMER.BIN_TAKEN": {
    field: "bin",
    message: "Another customer in this organization already uses this BIN.",
  },
  "CUSTOMER.PHONE_TAKEN": {
    field: "phone",
    message: "Another customer in this organization already has this phone number.",
  },
  "CUSTOMER.PHONE_INVALID": {
    field: "phone",
    message: "The phone number must be 6 to 15 digits, optionally starting with +.",
  },
  "CUSTOMER.EXTERNAL_REFERENCE_TAKEN": {
    field: "externalReference",
    message: "Another customer in this organization already uses this external reference.",
  },
};

type UpdateCustomerRequest = components["schemas"]["UpdateCustomerRequest"];
type PriceCategoryValue = NonNullable<UpdateCustomerRequest["priceCategory"]>;

/**
 * The body for both create and edit: **every** editable field (the PUT replaces the customer); empty
 * means "none". The salesperson is not on this form yet — an edit carries it over.
 */
export function toCustomerRequest(
  values: CustomerFormValues,
  keep: { assignedTo?: string | null } = {},
): EveryField<UpdateCustomerRequest> {
  return {
    name: values.name.trim(),
    legalName: orNone(values.legalName),
    bin: orNone(values.bin),
    source: values.source,
    externalReference: orNone(values.externalReference),
    category: orNone(values.category),
    phone: normalizePhone(values.phone) ?? undefined,
    priceCategory: (values.priceCategory || undefined) as PriceCategoryValue | undefined,
    assignedTo: keep.assignedTo ?? undefined,
    creditLimit: orNone(values.creditLimit),
    paymentTermsDays: values.paymentTermsDays.trim() ? Number(values.paymentTermsDays) : undefined,
    notes: orNone(values.notes),
  };
}

/** An empty form, or one filled from the customer being edited. */
export function customerFormDefaults(customer?: {
  code: string;
  name: string;
  legalName: string | null;
  bin: string | null;
  phone: string | null;
  stage: CustomerStage;
  source: keyof typeof CUSTOMER_SOURCE;
  category: string | null;
  externalReference: string | null;
  priceCategory: string | null;
  creditLimit: string | null;
  paymentTermsDays: number | null;
  notes: string | null;
}): CustomerFormValues {
  return {
    code: customer?.code ?? "",
    name: customer?.name ?? "",
    legalName: customer?.legalName ?? "",
    bin: customer?.bin ?? "",
    phone: customer?.phone ?? "",
    stage: customer?.stage ?? "LEAD",
    source: customer?.source ?? "MANUAL",
    category: customer?.category ?? "",
    externalReference: customer?.externalReference ?? "",
    priceCategory: customer?.priceCategory ?? "",
    creditLimit: customer?.creditLimit ? customer.creditLimit.replace(/\.?0+$/, "") : "",
    paymentTermsDays: customer?.paymentTermsDays != null ? String(customer.paymentTermsDays) : "",
    notes: customer?.notes ?? "",
  };
}

import {
  EMPTY_POINT_DRAFT,
  isEmptyDraft,
  pointDraftProblem,
  pointDraftSchema,
  toPointRequest,
  type PointDraft,
} from "@/lib/geo/point-draft";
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
import type { components } from "@/generated/schema";
import { fromLocalInput, toLocalInput } from "@/domain/datetime";
import type { CustomerAddressRow, CustomerContactRow, CustomerInteractionRow } from "./mappers";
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

/** What the server says about a refused place (the catalog's words). */
export const GEO_POINT_INVALID_MESSAGE =
  "The map location is not usable: latitude must be between -90 and 90 and longitude between -180 and 180, both are needed, and 0, 0 is refused as the usual sign of a missing location.";

const ADDRESS_TYPES = ["BILLING", "SHIPPING", "REGISTERED", "OTHER"] as const;

export const customerAddressFormSchema = z
  .object({
    addressType: z.enum(ADDRESS_TYPES),
    line1: optionalText(200),
    line2: optionalText(200),
    city: optionalText(100),
    district: optionalText(100),
    postalCode: optionalText(20),
    isDefault: z.boolean(),
    /** Where the address is on the map, optional, only when the address is first created (a saved one has its own commands). */
    point: pointDraftSchema,
  })
  .check((ctx) => {
    const problem = pointDraftProblem(ctx.value.point as PointDraft);
    if (problem) {
      ctx.issues.push({
        code: "custom",
        message: problem.message,
        input: ctx.value,
        path: ["point", problem.field],
      });
    }
  });

export type CustomerAddressFormValues = z.infer<typeof customerAddressFormSchema>;

export const CUSTOMER_ADDRESS_FORM_FIELDS = [
  "addressType",
  "line1",
  "line2",
  "city",
  "district",
  "postalCode",
  "isDefault",
  "point",
] as const;

export const CUSTOMER_ADDRESS_ERROR_FIELDS: Record<string, FieldErrorRule<CustomerAddressFormValues>> = {
  "CUSTOMER.GEO_POINT_INVALID": { field: "point.latitude", message: GEO_POINT_INVALID_MESSAGE },
};

export function customerAddressFormDefaults(address?: CustomerAddressRow | null): CustomerAddressFormValues {
  return {
    addressType: address?.addressType ?? "BILLING",
    line1: address?.address?.line1 ?? "",
    line2: address?.address?.line2 ?? "",
    city: address?.address?.city ?? "",
    district: address?.address?.district ?? "",
    postalCode: address?.address?.postalCode ?? "",
    isDefault: address?.isDefault ?? false,
    point: { ...EMPTY_POINT_DRAFT },
  };
}

type CreateCustomerAddressRequest = components["schemas"]["CreateCustomerAddressRequest"];
type UpdateCustomerAddressRequest = components["schemas"]["UpdateCustomerAddressRequest"];

export function toCustomerAddressRequest(
  values: CustomerAddressFormValues,
): EveryField<CreateCustomerAddressRequest & UpdateCustomerAddressRequest> {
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
    // The map point has its own commands (`PUT`/`DELETE …/point`); an address text save never carries one.
    point: undefined,
  };
}

/** A new address may be created with its place on the map (an address with only a place is valid: a customer found in the field). */
export function toCreateCustomerAddressRequest(values: CustomerAddressFormValues) {
  return { ...toCustomerAddressRequest(values), point: toPointRequest(values.point) };
}

/** Setting the location of a saved address: one place, required (to take it away is its own command). */
export const addressPointFormSchema = z.object({ point: pointDraftSchema }).check((ctx) => {
  const draft = ctx.value.point as PointDraft;
  const problem = isEmptyDraft(draft)
    ? { field: "latitude" as const, message: "Enter the place, or use one of the buttons below." }
    : pointDraftProblem(draft);
  if (problem) {
    ctx.issues.push({
      code: "custom",
      message: problem.message,
      input: ctx.value,
      path: ["point", problem.field],
    });
  }
});

export type AddressPointFormValues = z.infer<typeof addressPointFormSchema>;

export const ADDRESS_POINT_FORM_FIELDS = ["point"] as const;

export const ADDRESS_POINT_ERROR_FIELDS: Record<string, FieldErrorRule<AddressPointFormValues>> = {
  "CUSTOMER.GEO_POINT_INVALID": { field: "point.latitude", message: GEO_POINT_INVALID_MESSAGE },
};

export const customerContactFormSchema = z.object({
  name: requiredText(200, "Enter a name."),
  designation: optionalText(100),
  phone: z
    .string()
    .check(z.maxLength(50), z.refine(isValidPhone, "6 to 15 digits, e.g. 01711-000000 or +8801711000000.")),
  email: optionalEmail(200),
  primary: z.boolean(),
});

export type CustomerContactFormValues = z.infer<typeof customerContactFormSchema>;

export const CUSTOMER_CONTACT_FORM_FIELDS = ["name", "designation", "phone", "email", "primary"] as const;

export const CUSTOMER_CONTACT_ERROR_FIELDS: Record<string, FieldErrorRule<CustomerContactFormValues>> = {
  "CUSTOMER.PHONE_INVALID": {
    field: "phone",
    message: "The phone number must be 6 to 15 digits, optionally starting with +.",
  },
};

export function customerContactFormDefaults(contact?: CustomerContactRow | null): CustomerContactFormValues {
  return {
    name: contact?.name ?? "",
    designation: contact?.designation ?? "",
    phone: contact?.phone ?? "",
    email: contact?.email ?? "",
    primary: contact?.primary ?? false,
  };
}

type CreateCustomerContactRequest = components["schemas"]["CreateCustomerContactRequest"];
type UpdateCustomerContactRequest = components["schemas"]["UpdateCustomerContactRequest"];

export function toCustomerContactRequest(
  values: CustomerContactFormValues,
): EveryField<CreateCustomerContactRequest & UpdateCustomerContactRequest> {
  return {
    name: values.name.trim(),
    designation: orNone(values.designation),
    phone: normalizePhone(values.phone) ?? undefined,
    email: orNone(values.email),
    primary: values.primary,
  };
}

export const INTERACTION_TYPES = ["VISIT", "CALL", "EMAIL", "MEETING", "OTHER"] as const;

export const customerInteractionFormSchema = z.object({
  interactionType: z.enum(INTERACTION_TYPES),
  occurredAt: z.string().check(z.minLength(1, "Enter date and time.")),
  notes: optionalText(2000),
});

export type CustomerInteractionFormValues = z.infer<typeof customerInteractionFormSchema>;

export const CUSTOMER_INTERACTION_FORM_FIELDS = ["interactionType", "occurredAt", "notes"] as const;

export const CUSTOMER_INTERACTION_ERROR_FIELDS: Record<
  string,
  FieldErrorRule<CustomerInteractionFormValues>
> = {};

export function customerInteractionFormDefaults(
  timeZone: string | null,
  interaction?: CustomerInteractionRow | null,
): CustomerInteractionFormValues {
  return {
    interactionType: interaction?.interactionType ?? "CALL",
    occurredAt: toLocalInput(interaction?.occurredAt ?? new Date().toISOString(), timeZone ?? "UTC"),
    notes: interaction?.notes ?? "",
  };
}

type CreateCustomerInteractionRequest = components["schemas"]["CreateCustomerInteractionRequest"];
type UpdateCustomerInteractionRequest = components["schemas"]["UpdateCustomerInteractionRequest"];

export function toCustomerInteractionRequest(
  values: CustomerInteractionFormValues,
  timeZone: string | null,
): EveryField<CreateCustomerInteractionRequest & UpdateCustomerInteractionRequest> {
  return {
    interactionType: values.interactionType,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    notes: orNone(values.notes),
  };
}

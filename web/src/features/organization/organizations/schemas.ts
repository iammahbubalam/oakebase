import * as z from "zod/mini";
import { codeField, optionalText, orNone, requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { normalizeCode } from "@/domain/code";
import type { components } from "@/generated/schema";

type CreateOrganizationRequest = components["schemas"]["CreateOrganizationRequest"];

/** Mirrors `CreateOrganizationRequest`: the code and the currency are fixed once the company exists. */
export const organizationFormSchema = z.object({
  code: codeField(),
  name: requiredText(200, "Enter a name."),
  legalName: optionalText(200),
  bin: optionalText(20),
  baseCurrency: z
    .string()
    .check(z.trim(), z.regex(/^[A-Za-z]{3}$/, "Use a 3-letter currency code, for example BDT.")),
  fiscalYearStartMonth: z.string().check(z.regex(/^(?:[1-9]|1[0-2])$/, "Choose a month.")),
  timezone: z.string().check(z.minLength(1, "Choose a timezone."), z.maxLength(50)),
});

export type OrganizationFormValues = z.infer<typeof organizationFormSchema>;

export const ORGANIZATION_FORM_FIELDS = [
  "code",
  "name",
  "legalName",
  "bin",
  "baseCurrency",
  "fiscalYearStartMonth",
  "timezone",
] as const;

export const ORGANIZATION_ERROR_FIELDS: Record<string, FieldErrorRule<OrganizationFormValues>> = {
  "ORGANIZATION.CODE_TAKEN": { field: "code", message: "Another company already uses this code." },
};

/** Bangladesh: taka, a July fiscal year, Dhaka time (the backend's own defaults). */
export function organizationFormDefaults(): OrganizationFormValues {
  return {
    code: "",
    name: "",
    legalName: "",
    bin: "",
    baseCurrency: "BDT",
    fiscalYearStartMonth: "7",
    timezone: "Asia/Dhaka",
  };
}

export function toCreateOrganizationRequest(
  values: OrganizationFormValues,
): EveryField<CreateOrganizationRequest> {
  return {
    code: normalizeCode(values.code),
    name: values.name.trim(),
    legalName: orNone(values.legalName),
    bin: orNone(values.bin),
    baseCurrency: values.baseCurrency.trim().toUpperCase(),
    fiscalYearStartMonth: Number(values.fiscalYearStartMonth),
    timezone: values.timezone,
  };
}

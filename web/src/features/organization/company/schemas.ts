import * as z from "zod/mini";
import { optionalText, requiredText } from "@/data/forms/fields";

/** Mirrors `UpdateOrganizationRequest`; the code and base currency are not editable. */
export const companyFormSchema = z.object({
  name: requiredText(200, "Enter a name."),
  legalName: optionalText(200),
  bin: optionalText(20),
  fiscalYearStartMonth: z.string().check(z.regex(/^(?:[1-9]|1[0-2])$/, "Choose a month.")),
  timezone: z.string().check(z.minLength(1, "Choose a timezone."), z.maxLength(50)),
});

export type CompanyFormValues = z.infer<typeof companyFormSchema>;

export const COMPANY_FORM_FIELDS = ["name", "legalName", "bin", "fiscalYearStartMonth", "timezone"] as const;

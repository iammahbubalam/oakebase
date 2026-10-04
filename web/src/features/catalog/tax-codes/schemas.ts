import * as z from "zod/mini";
import { codeField, requiredText } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";

/** Mirrors `CreateTaxCodeRequest`: code, name ≤ 100, a rate from 0 to 100 with at most 2 decimals. */
export const taxCodeFormSchema = z.object({
  code: codeField(),
  name: requiredText(100, "Enter a name."),
  rate: z
    .string()
    .check(
      z.refine(
        (v) => /^[0-9]{1,3}(\.[0-9]{1,2})?$/.test(v.trim()) && Number(v) <= 100,
        "A percentage from 0 to 100, at most 2 decimals.",
      ),
    ),
  priceInclusive: z.boolean(),
});

export type TaxCodeFormValues = z.infer<typeof taxCodeFormSchema>;

export const TAX_CODE_FORM_FIELDS = ["code", "name", "rate", "priceInclusive"] as const;

export const TAX_CODE_ERROR_FIELDS: Record<string, FieldErrorRule<TaxCodeFormValues>> = {
  "CATALOG.TAX_CODE_TAKEN": {
    field: "code",
    message: "Another tax code already uses this code — codes are shared by every organization.",
  },
};

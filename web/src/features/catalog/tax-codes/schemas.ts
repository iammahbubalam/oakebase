import * as z from "zod/mini";
import { CODE_MAX_LENGTH, CODE_PATTERN, CODE_RULE_MESSAGE } from "@/domain/code";

/** Mirrors `CreateTaxCodeRequest`: code, name ≤ 100, a rate from 0 to 100 with at most 2 decimals. */
export const taxCodeFormSchema = z.object({
  code: z
    .string()
    .check(
      z.trim(),
      z.minLength(1, "Enter a code."),
      z.maxLength(CODE_MAX_LENGTH, `At most ${CODE_MAX_LENGTH} characters.`),
      z.regex(CODE_PATTERN, CODE_RULE_MESSAGE),
    ),
  name: z
    .string()
    .check(z.trim(), z.minLength(1, "Enter a name."), z.maxLength(100, "At most 100 characters.")),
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

export const TAX_CODE_ERROR_FIELDS: Record<string, { field: keyof TaxCodeFormValues; message: string }> = {
  "CATALOG.TAX_CODE_TAKEN": {
    field: "code",
    message: "Another tax code already uses this code — codes are shared by every organization.",
  },
};
